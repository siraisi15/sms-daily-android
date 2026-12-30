package org.fossify.messages.daily;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts only facts written in a pickup SMS. It never decides that a parcel is still uncollected:
 * a received notice can be old or already handled, so cards say "取件提醒" and show the receive time.
 */
final class ParcelParser {
    static final class Parcel {
        final long smsId;
        final long date;
        final String location;
        final String detail;
        final String code;

        Parcel(long smsId, long date, String location, String detail, String code) {
            this.smsId = smsId;
            this.date = date;
            this.location = location == null ? "" : location;
            this.detail = detail == null ? "" : detail;
            this.code = code == null ? "" : code;
        }
    }

    private static final String CODE_KEYWORDS =
            "(?:自提码|自提号|自提编号|自提密码|自提口令|取件码|取货码|提货码|取件号|取货号|提货号|取件编号|取货编号|提货编号|"
                    + "取件密码|取货密码|提货密码|取件口令|取物码|开柜码|签收码|领取码|柜码|提取码|(?i:pick[ -]?up code|collection code|locker code))";
    private static final String CODE_TOKEN = "[A-Za-z0-9][A-Za-z0-9\\-*#]{1,19}";
    /** Require a space here. CODE_TOKEN handles unspaced codes, including hyphenated ones. */
    private static final String SPACED_DIGITS = "[0-9]{1,4}(?:[ -][0-9]{1,4}){0,4} [0-9][A-Za-z0-9*#-]{0,17}";
    private static final String CODE_VALUE = "(?:" + SPACED_DIGITS + "|" + CODE_TOKEN + ")";
    private static final Pattern CODE = Pattern.compile(CODE_KEYWORDS
            + "(?:\\s|[:：]|为|是|(?i:is\\b)|【|\\[|（|\\()*(" + CODE_VALUE + ")");
    /** A code may precede its keyword too: "72-8041 是我的自提码吗？". */
    private static final String BEFORE_GAP =
            "[ \\t,，]*(?:(?:是|为|作|叫|我的|你的|他的|她的|这个|那个)[ \\t,，]*)*"
                    + "(?:[ \\t]+(?:(?:is|are|was|as|the|my|your|his|her|our|their|a|an|this|that)[ \\t]+)*)?";
    private static final Pattern CODE_BEFORE = Pattern.compile(
            "(?<![A-Za-z0-9-])(" + CODE_VALUE + ")(" + BEFORE_GAP + ")(" + CODE_KEYWORDS + ")");
    private static final Pattern HEAD_BRACKET = Pattern.compile("^\\s*[【\\[]([^】\\]]{1,24})[】\\]]");
    private static final Pattern HEAD_COLON = Pattern.compile("^\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{2,16})\\s*[：:]");
    private static final String VERBS =
            "(?:已到达|已送达|已到|已存至|已存入|已投放至|已投放|已放至|已放到|已放在|已存放于|已存放至|"
                    + "已存放|已投递至|请到|请至|请前往|请移步至|请移步到|前往|位于|取件地址|取件地点|"
                    + "取件点|代收点|存放点|领取地点|地址|地点)";
    private static final Pattern DETAIL = Pattern.compile(VERBS
            + "[\\s:：]*([^，,。！!；;\\n]{2,32})");
    private static final Pattern CODE_THEN_TO = Pattern.compile(CODE_KEYWORDS
            + "[^，。；;\\n]{0,24}?(?:到|至)\\s*([^，,。！!；;\\n]{2,32})");
    private static final Pattern LOCATION_NOUN = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z0-9]{1,12}(?:号柜|快递柜|智能柜|自提柜|驿站|服务点|门店|快递超市|快递点|代收点|便利店))");
    private static final Pattern KNOWN_BRAND = Pattern.compile(
            "(丰巢智能柜|丰巢快递柜|丰巢科技|丰巢|菜鸟驿站|菜鸟裹裹|兔喜快递超市|兔喜生活|妈妈驿站|近邻宝|"
                    + "中邮速递易|速递易|格格货栈|日日顺|顺丰速运|顺丰|京东快递|申通快递|中通快递|圆通速递|"
                    + "韵达快递|极兔速递|德邦快递|邮政EMS|中国邮政)");
    private static final Pattern PICKUP_SIGNAL = Pattern.compile(
            "自提码|自提号|自提编号|自提密码|自提口令|自提|取件码|取货码|提货码|取件号|取货号|提货号|取件编号|取件密码|取货密码|提货密码|"
                    + "取件口令|开柜码|签收码|领取码|驿站|丰巢|菜鸟|兔喜|近邻宝|速递易|妈妈驿站|"
                    + "快递柜|智能柜|自提柜|自提点|待取件|请取件|请取货|凭码取|快递已到|包裹已到|快递已到达");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM月dd日 HH:mm");
    private static final DateTimeFormatter YEAR_DAY = DateTimeFormatter.ofPattern("yyyy年MM月dd日 HH:mm");

    private ParcelParser() {}

    static List<Parcel> parse(List<SmsRecord> records) {
        ArrayList<Parcel> result = new ArrayList<>();
        if (records == null) return result;
        for (SmsRecord record : records) {
            String body = normalize(record.body);
            if (Report.decide(body).kind != Report.Kind.PICKUP) continue;
            String code = extractCode(body);
            String head = head(body);
            String brand = normalizeBrand(head);
            if (brand == null) {
                Matcher known = KNOWN_BRAND.matcher(body);
                if (known.find()) brand = canonicalBrand(known.group(1));
            }
            String detail = extractDetail(body, brand);
            String location = brand;
            if (location == null) {
                if (isUsableHead(head)) {
                    location = cleanName(head, 18);
                } else {
                    location = "取件提醒";
                }
            }
            if ((detail == null || detail.isEmpty()) && location.equals("取件提醒") && isUsableHead(head))
                detail = cleanName(head, 28);
            if (detail != null && detail.equals(location)) detail = "";
            result.add(new Parcel(record.id, record.date, location, detail, code));
        }
        Collections.sort(result, new Comparator<Parcel>() {
            @Override public int compare(Parcel a, Parcel b) {
                int time = Long.compare(b.date, a.date);
                return time != 0 ? time : Long.compare(b.smsId, a.smsId);
            }
        });
        return result;
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        StringBuilder normalized = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 0xff10 && c <= 0xff19) c = (char) ('0' + c - 0xff10);
            else if (c >= 0xff21 && c <= 0xff3a) c = (char) ('A' + c - 0xff21);
            else if (c >= 0xff41 && c <= 0xff5a) c = (char) ('a' + c - 0xff41);
            normalized.append(c);
        }
        return normalized.toString().replaceAll("[\\s\\u3000]+", " ").trim();
    }

    static String extractCode(String raw) {
        Matcher matcher = CODE.matcher(normalize(raw));
        while (matcher.find()) {
            String code = matcher.group(1).replaceAll("[-*#]+$", "");
            if (validCode(code)) return code;
        }
        return "";
    }

    private static boolean validCode(String code) {
        return code != null && code.length() >= 2 && code.length() <= 20
                && code.matches("[A-Za-z0-9][A-Za-z0-9\\-*# ]*")
                && code.matches(".*\\d.*");
    }

    /** In an explicit pickup-code context, digit codes and uppercase letter codes are secrets. */
    private static boolean redactablePickupCode(String code) {
        if (code == null || code.length() < 2 || code.length() > 20) return false;
        if (!code.matches("[A-Za-z0-9][A-Za-z0-9\\-*# ]*")) return false;
        if (code.matches(".*\\d.*")) return true;
        return code.matches("[A-Z]{4,20}");
    }

    /** Always applied before text can be shown in an outbound preview, regardless of message category. */
    static String redactPickupCodes(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        Matcher matcher = CODE.matcher(raw);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            if (!redactablePickupCode(matcher.group(1))) continue;
            String whole = matcher.group(0);
            String code = matcher.group(1);
            int relative = whole.lastIndexOf(code);
            String replacement = whole.substring(0, relative) + "[取件码已隐藏]";
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        Matcher before = CODE_BEFORE.matcher(result.toString());
        StringBuffer reversed = new StringBuffer();
        while (before.find()) {
            if (!redactablePickupCode(before.group(1))) continue;
            before.appendReplacement(reversed, Matcher.quoteReplacement(
                    "[取件码已隐藏]" + before.group(2) + before.group(3)));
        }
        before.appendTail(reversed);
        return reversed.toString();
    }

    static boolean looksLikePickupData(String body) {
        if (body == null) return false;
        Report.Kind kind = Report.decide(body).kind;
        return kind == Report.Kind.PICKUP || kind == Report.Kind.LOGISTICS
                || PICKUP_SIGNAL.matcher(body).find();
    }

    private static String head(String body) {
        Matcher bracket = HEAD_BRACKET.matcher(body);
        if (bracket.find()) return bracket.group(1).trim();
        Matcher colon = HEAD_COLON.matcher(body);
        if (colon.find()) return colon.group(1).trim();
        return null;
    }

    private static String normalizeBrand(String head) {
        if (head == null) return null;
        String name = cleanName(head, 24);
        if (name.isEmpty()) return null;
        Matcher known = KNOWN_BRAND.matcher(name);
        if (known.find()) return canonicalBrand(known.group(1));
        if (name.matches(".*(?:驿站|快递|速递|速运|物流|生活超市|智能柜|快递柜|自提柜).*")
                && !name.matches(".*(?:通知|提醒|提示|短信).*")) return name;
        return null;
    }

    private static String canonicalBrand(String raw) {
        if (raw.contains("丰巢")) return "丰巢智能柜";
        if (raw.contains("菜鸟驿站")) return "菜鸟驿站";
        if (raw.contains("兔喜")) return "兔喜快递超市";
        if (raw.contains("妈妈驿站")) return "妈妈驿站";
        if (raw.contains("近邻宝")) return "近邻宝";
        if (raw.contains("速递易")) return "速递易";
        if (raw.contains("格格货栈")) return "格格货栈";
        if (raw.contains("日日顺")) return "日日顺";
        if (raw.contains("邮政") || raw.equalsIgnoreCase("EMS")) return "中国邮政";
        return raw;
    }

    private static String cleanName(String raw, int limit) {
        if (raw == null) return "";
        String name = raw.trim().replaceAll("^[\\s:：]+|[\\s:：]+$", "");
        name = name.replaceAll("(?:短信通知|快递通知|服务通知|温馨提示|通知|提醒|提示)$", "").trim();
        if (name.length() > limit) name = name.substring(0, limit);
        return name;
    }

    private static boolean isUsableHead(String head) {
        if (head == null) return false;
        String name = cleanName(head, 24);
        if (name.length() < 2) return false;
        return !name.matches("温馨提示|服务通知|短信通知|快递通知|通知|提醒|消息提醒|信息通知|快递服务|取件通知");
    }

    private static String extractDetail(String body, String brand) {
        Matcher matcher = DETAIL.matcher(body);
        while (matcher.find()) {
            String detail = cleanDetail(matcher.group(1), brand);
            if (!detail.isEmpty()) return detail;
        }
        matcher = CODE_THEN_TO.matcher(body);
        while (matcher.find()) {
            String detail = cleanDetail(matcher.group(1), brand);
            if (!detail.isEmpty()) return detail;
        }
        matcher = LOCATION_NOUN.matcher(body);
        while (matcher.find()) {
            String detail = cleanDetail(matcher.group(1), brand);
            if (!detail.isEmpty() && !detail.equals(brand)) return detail;
        }
        return "";
    }

    private static String cleanDetail(String raw, String brand) {
        if (raw == null) return "";
        String value = raw.trim();
        value = value.replaceFirst("^[【\\[][^】\\]]{1,22}[】\\]]\\s*", "");
        int cut = value.length();
        String[] stops = {"取件", "取货", "领取", "自取", "拿取", "请", "并", "凭", "，", ","};
        for (String stop : stops) {
            int at = value.indexOf(stop);
            if (at >= 0 && at < cut) cut = at;
        }
        value = value.substring(0, cut).trim();
        value = value.replaceAll("[。.!！;；:：]+$", "").trim();
        value = value.replaceAll("^[（(\\s]+|[）)\\s]+$", "");
        if (brand != null && value.startsWith(brand)) value = value.substring(brand.length()).trim();
        value = value.replaceAll("^[（(\\s]+|[）)\\s]+$", "");
        if (value.equals(brand) || value.length() < 2) return "";
        if (value.length() > 28) value = value.substring(0, 28);
        return value;
    }

    static String timeLabel(long atMillis, long nowMillis, ZoneId zone) {
        LocalDate day = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate();
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate();
        String clock = CLOCK.format(Instant.ofEpochMilli(atMillis).atZone(zone));
        if (day.equals(today)) return "今天 " + clock;
        if (day.equals(today.minusDays(1))) return "昨天 " + clock;
        if (day.getYear() == today.getYear()) return MONTH_DAY.format(Instant.ofEpochMilli(atMillis).atZone(zone));
        return YEAR_DAY.format(Instant.ofEpochMilli(atMillis).atZone(zone));
    }
}
