package org.fossify.messages.daily;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local, deterministic reading of settled bank SMS. It is deliberately not a full accounting engine:
 * reminders, balances and foreign-currency amounts are excluded, and only CNY amounts with a clear
 * transaction category are totalled. The screen states these limits next to the numbers.
 */
final class LedgerParser {
    enum Direction { INCOME, EXPENSE, REPAYMENT }

    static final class Entry {
        final long smsId;
        final long date;
        final long amountCents;
        final Direction direction;
        final String label;
        final String bank;

        Entry(long smsId, long date, long amountCents, Direction direction, String label, String bank) {
            this.smsId = smsId;
            this.date = date;
            this.amountCents = amountCents;
            this.direction = direction;
            this.label = label;
            this.bank = bank;
        }
    }

    static final class Summary {
        final List<Entry> entries = new ArrayList<>();
        long incomeCents;
        long expenseCents;
        int incomeCount;
        int expenseCount;
        int repaymentCount;

        public int count() {
            return entries.size();
        }
    }

    private static final Pattern AMOUNT = Pattern.compile(
            "(?:(?:人民币|RMB|CNY|CN¥|¥|￥)\\s*((?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d{1,2})?)"
                    + "|((?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d{1,2})?)\\s*元)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD = Pattern.compile("^\\s*[【\\[]([^】\\]]{1,24})[】\\]]");
    private static final Pattern GENERIC_BANK = Pattern.compile(
            "(?:^|[，,。；;\\s：:】」])([\\u4e00-\\u9fa5]{2,10}(?:银行|信用社))");
    private static final String[] BANKS = {
            "中国工商银行", "工商银行", "中国建设银行", "建设银行", "中国农业银行", "农业银行",
            "中国邮政储蓄银行", "邮储银行", "中国银行", "交通银行", "招商银行", "中信银行",
            "中国光大银行", "光大银行", "华夏银行", "中国民生银行", "民生银行", "广发银行",
            "平安银行", "上海浦东发展银行", "浦发银行", "兴业银行", "浙商银行", "恒丰银行",
            "渤海银行", "北京银行", "上海银行", "江苏银行", "南京银行", "宁波银行", "杭州银行",
            "徽商银行", "网商银行", "微众银行", "云闪付", "银联"
    };
    private static final String[] EXCLUDED_BEFORE = {
            "余额", "可用", "额度", "剩余", "应还", "最低", "积分", "待还", "欠款", "优惠",
            "立减", "返现", "抵扣", "手续费", "年费", "利息", "原价", "限额", "最高", "已用",
            "总额", "冻结", "预授权", "总欠款", "取现", "账单金额", "原额度", "可用额"
    };
    private static final String[] EXCLUDED_AFTER = {
            "万", "亿", "千", "百", "美元", "美金", "港币", "港元", "欧元", "日元", "英镑",
            "USD", "HKD", "EUR", "JPY", "GBP"
    };
    private static final String[] CLAUSE_BREAKS = {"，", ",", "。", ";", "；", "！", "!", "？", "?", "\n", "\r"};

    private LedgerParser() {}

    static Summary parse(List<SmsRecord> records) {
        Summary summary = new Summary();
        if (records == null) return summary;
        for (SmsRecord record : records) {
            String body = record.body;
            Report.Kind kind = Report.decide(body).kind;
            Direction direction;
            String label;
            if (kind == Report.Kind.IN) {
                direction = Direction.INCOME;
                label = "收入";
            } else if (kind == Report.Kind.REFUND) {
                direction = Direction.INCOME;
                label = "退款入账";
            } else if (kind == Report.Kind.OUT) {
                direction = Direction.EXPENSE;
                label = "支出";
            } else if (kind == Report.Kind.PAID) {
                direction = Direction.REPAYMENT;
                label = "还款回执";
            } else {
                continue;
            }
            long cents = extractAmountCents(body);
            if (cents <= 0) continue;
            Entry entry = new Entry(record.id, record.date, cents, direction, label, extractBank(body));
            summary.entries.add(entry);
            if (direction == Direction.INCOME) {
                summary.incomeCents += cents;
                summary.incomeCount++;
            } else if (direction == Direction.EXPENSE) {
                summary.expenseCents += cents;
                summary.expenseCount++;
            } else {
                summary.repaymentCount++;
            }
        }
        Collections.sort(summary.entries, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                int time = Long.compare(b.date, a.date);
                return time != 0 ? time : Long.compare(b.smsId, a.smsId);
            }
        });
        return summary;
    }

    static long extractAmountCents(String raw) {
        if (raw == null) return -1;
        String text = normalizeAmounts(raw);
        Matcher matcher = AMOUNT.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            if (start > 0) {
                char before = text.charAt(start - 1);
                if (Character.isDigit(before) || before == '.' || before == ',') continue;
            }
            String number = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (excludedBefore(text, start)) continue;
            int after = matcher.end();
            String tail = text.substring(after).replaceFirst("^\\s+", "");
            if (!tail.isEmpty() && (Character.isDigit(tail.charAt(0)) || tail.charAt(0) == '.')) continue;
            if (excludedAfter(tail)) continue;
            try {
                BigDecimal amount = new BigDecimal(number.replace(",", ""))
                        .movePointRight(2).setScale(0, RoundingMode.UNNECESSARY);
                long cents = amount.longValueExact();
                if (cents > 0 && cents <= 9_000_000_000_000_000L) return cents;
            } catch (ArithmeticException | NumberFormatException bad) {
                continue;
            }
        }
        return -1;
    }

    private static String normalizeAmounts(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 0xff10 && c <= 0xff19) c = (char) ('0' + c - 0xff10);
            else if (c == 0xff0e) c = '.';
            out.append(c);
        }
        return out.toString();
    }

    private static boolean excludedBefore(String text, int start) {
        String before = text.substring(Math.max(0, start - 16), start);
        int cut = -1;
        for (String stop : new String[]{",", "，", "。", "；", ";", "：", ":", "！", "!", "？", "?", "\n", "\r"}) {
            int at = before.lastIndexOf(stop);
            if (at > cut) cut = at;
        }
        String clause = before.substring(cut + 1);
        for (String word : EXCLUDED_BEFORE) if (clause.contains(word)) return true;
        return false;
    }

    private static boolean excludedAfter(String tail) {
        for (String word : EXCLUDED_AFTER) {
            if (tail.regionMatches(true, 0, word, 0, word.length())) return true;
        }
        return false;
    }

    static String extractBank(String body) {
        if (body == null) return "短信通知";
        Matcher head = HEAD.matcher(body);
        if (head.find()) {
            String candidate = head.group(1).trim();
            if (candidate.contains("银行") || candidate.contains("信用社") || candidate.contains("信用卡")) {
                return trimBank(candidate);
            }
        }
        int bestAt = Integer.MAX_VALUE;
        String best = null;
        for (String bank : BANKS) {
            int at = body.indexOf(bank);
            if (at >= 0 && (at < bestAt || (at == bestAt && best != null && bank.length() > best.length()))) {
                bestAt = at;
                best = bank;
            }
        }
        if (best != null) return best;
        Matcher generic = GENERIC_BANK.matcher(body);
        if (generic.find()) return trimBank(generic.group(1));
        return "短信通知";
    }

    private static String trimBank(String raw) {
        String name = raw.trim();
        name = name.replaceFirst("^(?:尊敬的|您的|您|来自|根据)", "");
        if (name.length() > 18) name = name.substring(0, 18);
        return name.isEmpty() ? "短信通知" : name;
    }

    static String amountText(long cents) {
        DecimalFormat format = new DecimalFormat("¥#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        return format.format(BigDecimal.valueOf(cents, 2));
    }

    static String signedAmountText(Entry entry) {
        if (entry.direction == Direction.INCOME) return "+" + amountText(entry.amountCents);
        if (entry.direction == Direction.EXPENSE) return "-" + amountText(entry.amountCents);
        return amountText(entry.amountCents);
    }
}
