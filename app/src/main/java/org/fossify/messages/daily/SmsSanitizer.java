package org.fossify.messages.daily;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only redacted, bounded inbox text reaches the preview and the provider. */
final class SmsSanitizer {
    static final int MAX_PROMPT_CHARS = 2000;

    static final class Payload {
        final String text;
        final String categoriesLine;
        final int total;
        final int categorized;
        final String range;
        final int included;
        final int omittedOtp;

        Payload(String text, String categoriesLine, int total, int categorized, int included,
                int omittedOtp, String range) {
            this.text = text;
            this.categoriesLine = categoriesLine;
            this.total = total;
            this.categorized = categorized;
            this.included = included;
            this.range = range;
            this.omittedOtp = omittedOtp;
        }
    }

    private static final Pattern PHONE = Pattern.compile(
            "(?<![0-9])(?:(?:\\+|00)?86[\\s-]?)?1[3-9](?:[\\s-]?[0-9]){9}(?![0-9])");
    private static final Pattern INTERNATIONAL_PHONE = Pattern.compile(
            "(?<![0-9A-Za-z])\\+\\d{1,3}(?:[\\s-]?\\(?\\d{1,4}\\)?){2,4}(?![0-9])");
    private static final Pattern OTHER_PHONE = Pattern.compile(
            "(?<![0-9])(?:0\\d{2,3}-?\\d{7,8}|400-?\\d{3}-?\\d{4}|800-?\\d{3}-?\\d{4})(?![0-9])");
    private static final Pattern LONG_DIGITS = Pattern.compile("(?<![0-9])[0-9](?:[ -]?[0-9]){10,}+[xX]?");
    private static final Pattern LONG_CARD = Pattern.compile("(?<![0-9])[0-9](?:[ -]?[0-9]){14,}+[xX]?");
    private static final Pattern PICKUP_GAP = Pattern.compile(
            "(?:凭|凭码|凭号码|提取码|柜码|凭取件号)[:： ]*([A-Za-z0-9][A-Za-z0-9-]{2,19})(?=取|领|到|在|前往|开|[，。 ])");
    private static final Pattern PICKUP_GROUP = Pattern.compile("(?<![0-9-])\\d{1,4}(?:-\\d{1,6}){1,2}(?![0-9-])");
    private static final Pattern URL = Pattern.compile("(?i)https?://[^\\s]+|www\\.[^\\s]+");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** Only applied when the text contains an independent OTP signal; avoids leaking numeric codes. */
    private static final Pattern CODE_TOKEN_WITH_DIGIT = Pattern.compile(
            "(?<![0-9A-Za-z-])(?=[A-Za-z0-9-]{4,20}(?![0-9A-Za-z-]))(?=[A-Za-z0-9-]*[0-9])[A-Za-z0-9-]+");
    private static final Pattern DIGIT_GROUP = Pattern.compile("(?<![0-9])[0-9](?:[\\s-]?[0-9]){3,11}(?![0-9])");
    /** OTP/alphanumeric code token directly next to an explicit OTP keyword. */
    private static final String OTP_CODE_TOKEN = "[A-Za-z0-9][A-Za-z0-9\\-*#]{1,19}";
    private static final String OTP_GAP_AFTER =
            "[ \\t]*(?:(?:[:：=]|为|是|is|are)[ \\t]*)?";
    private static final String OTP_GAP_BEFORE =
            "[ \\t,，]*(?:(?:是|为|作|叫|我的|你的|他的|她的|这个|那个)[ \\t,，]*)*"
                    + "(?:[ \\t]+(?:(?:is|are|was|as|the|my|your|his|her|our|their|a|an|this|that)[ \\t]+)*)?";
    private static final Pattern OTP_CODE_AFTER = Pattern.compile(
            "(" + SensitiveContent.OTP.pattern() + ")(" + OTP_GAP_AFTER + ")(" + OTP_CODE_TOKEN + ")",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OTP_CODE_BEFORE = Pattern.compile(
            "(?<![A-Za-z0-9-])(" + OTP_CODE_TOKEN + ")(" + OTP_GAP_BEFORE + ")("
                    + SensitiveContent.OTP.pattern() + ")",
            Pattern.CASE_INSENSITIVE);

    private SmsSanitizer() {}

    static Payload summary(Report report, List<SmsRecord> records, long now, ZoneId zone,
                           boolean maskPhone, boolean filterOtp) {
        return summary(report, records, "总结今日短信", zone, maskPhone, filterOtp);
    }

    static Payload summary(Report report, List<SmsRecord> records, String question, ZoneId zone,
                           boolean maskPhone, boolean filterOtp) {
        DateTimeFormatter time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
        DateTimeFormatter date = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone);
        String from = date.format(Instant.ofEpochMilli(report.start));
        String to = date.format(Instant.ofEpochMilli(report.end));
        String range = from.equals(to) ? from : from + " 至 " + to;
        StringBuilder details = new StringBuilder();
        int included = 0;
        java.util.ArrayList<SmsRecord> list = records == null
                ? new java.util.ArrayList<>() : new java.util.ArrayList<>(records);
        EnumMap<Report.Kind, Integer> counts = new EnumMap<>(Report.Kind.class);
        int omittedOtp = 0;
        list.removeIf(r -> r.date < report.start || r.date > report.end);
        list.sort((a,b) -> Long.compare(b.date, a.date));
        for (SmsRecord record : list) {
            String normalized = SensitiveContent.normalizeWidth(record.body == null ? "" : record.body).trim();
            if (normalized.isEmpty()) continue;
            Report.Kind kind = Report.decide(normalized).kind;
            if (kind == Report.Kind.OTP || SensitiveContent.looksLikeOtp(normalized)) {
                if (filterOtp) {
                    omittedOtp++;
                    continue;
                }
                kind = Report.Kind.OTP;
            } else if (kind != Report.Kind.LOGISTICS && (SensitiveContent.looksLikePickup(normalized)
                    || ParcelParser.extractCode(normalized).length() > 0)) {
                kind = Report.Kind.PICKUP;
            }
            // Never forward the body of a detected OTP, even if the user wants it counted.
            if (kind != Report.Kind.OTP && included < 100 && details.length() < 24000) {
                String body = redactFreeText(normalized, maskPhone, true);
                if (SensitiveContent.looksLikePickup(normalized) || kind == Report.Kind.PICKUP) {
                    body = PICKUP_GAP.matcher(body).replaceAll("[取件码已隐藏]");
                    body = PICKUP_GROUP.matcher(body).replaceAll("[取件码已隐藏]");
                }
                if (!body.isEmpty()) {
                    int limit = Math.min(1200, 24000 - details.length());
                    if (body.length() > limit) {
                        if (limit > 0 && Character.isHighSurrogate(body.charAt(limit-1))) limit--;
                        body = body.substring(0, limit) + "…";
                    }
                    details.append(time.format(Instant.ofEpochMilli(record.date))).append(" ")
                            .append(kind.title).append(" · ").append(body.replace('\n', ' ')).append('\n');
                    included++;
                }
            }
            Integer old = counts.get(kind);
            counts.put(kind, old == null ? 1 : old + 1);
        }
        int categorized = 0;
        StringBuilder categories = new StringBuilder();
        for (Report.Kind kind : Report.Kind.values()) {
            Integer count = counts.get(kind);
            if (count == null) continue;
            categorized += count;
            if (categories.length() > 0) categories.append("、");
            categories.append(kind.title).append(" ").append(count);
        }
        String categoriesLine = categories.toString();
        String text = "【用户问题】" + redactFreeText(question, maskPhone, true)
                + "\n【日期】" + range + "（" + zone.getId() + "）"
                + "\n【本机分类计数】" + categoriesLine
                + "\n【短信】共匹配 " + list.size() + " 条，附最近 " + included + " 条脱敏正文。仅依据所附内容分析。\n" + details;
        return new Payload(text, categoriesLine, list.size(), categorized, included, omittedOtp, range);
    }

    /**
     * Scrubs SMS bodies and user-authored text (free-form question or the single custom prompt) before it can be
     * sent. Paragraph breaks are preserved; only horizontal whitespace is normalised. Nothing is
     * silently truncated here. The settings EditText enforces MAX_PROMPT_CHARS in the UI.
     */
    static String redactFreeText(String raw, boolean maskPhone, boolean filterOtp) {
        String text = SensitiveContent.normalizeWidth(raw == null ? "" : raw)
                .replace("\r\n", "\n").replace('\r', '\n');
        text = text.replaceAll("[\\t\\f\\x0B ]+", " ");
        text = text.replaceAll(" *\\n *", "\n").trim();
        text = URL.matcher(text).replaceAll("[链接已省略]");
        text = EMAIL.matcher(text).replaceAll("[邮箱已省略]");
        text = ParcelParser.redactPickupCodes(text);
        text = redactOtpTokens(text);
        text = LONG_CARD.matcher(text).replaceAll("[长数字已隐藏]");
        text = PHONE.matcher(text).replaceAll("[手机号已隐藏]");
        if (maskPhone) {
            text = INTERNATIONAL_PHONE.matcher(text).replaceAll("[手机号已隐藏]");
            text = OTHER_PHONE.matcher(text).replaceAll("[手机号已隐藏]");
        }
        return LONG_DIGITS.matcher(text).replaceAll("[长数字已隐藏]").trim();
    }

    /**
     * Conservative scrub when an OTP-like word is present: hide code-like digit tokens and
     * code tokens directly adjacent to the explicit OTP keyword (including pure-letter codes).
     * Context scoping avoids masking ordinary English words such as "policy".
     */
    private static String redactOtpTokens(String text) {
        if (!SensitiveContent.looksLikeOtp(text)) return text;
        String masked = replaceOtpContext(text);
        masked = CODE_TOKEN_WITH_DIGIT.matcher(masked).replaceAll("[验证码已隐藏]");
        return DIGIT_GROUP.matcher(masked).replaceAll("[验证码已隐藏]");
    }

    private static String replaceOtpContext(String text) {
        Matcher after = OTP_CODE_AFTER.matcher(text);
        StringBuffer first = new StringBuffer();
        while (after.find()) {
            if (!redactableOtpToken(after.group(3), after.group(1))) continue;
            after.appendReplacement(first, Matcher.quoteReplacement(
                    after.group(1) + after.group(2) + "[验证码已隐藏]"));
        }
        after.appendTail(first);
        Matcher before = OTP_CODE_BEFORE.matcher(first.toString());
        StringBuffer second = new StringBuffer();
        while (before.find()) {
            if (!redactableOtpToken(before.group(1), before.group(3))) continue;
            before.appendReplacement(second, Matcher.quoteReplacement(
                    "[验证码已隐藏]" + before.group(2) + before.group(3)));
        }
        before.appendTail(second);
        return second.toString();
    }

    private static boolean redactableOtpToken(String token, String keyword) {
        if (token == null || token.length() < 2 || token.length() > 20) return false;
        if (token.matches(".*\\d.*")) return true;
        String letters = token.replace("-", "");
        if (!letters.matches("[A-Za-z]+") || letters.length() < 4) return false;
        if (letters.matches("[A-Z]+")) return true;
        return containsCjk(keyword);
    }

    private static boolean containsCjk(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') return true;
        }
        return false;
    }

}
