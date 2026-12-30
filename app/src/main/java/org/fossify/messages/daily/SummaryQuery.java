package org.fossify.messages.daily;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.*;

/** Resolve inbox scope on the device, before building any cloud request. */
final class SummaryQuery {
    private static final Pattern DAYS = Pattern.compile("(?:最近|过去|近)\\s*([0-9]{1,3}|[一二两三四五六七八九十]{1,3})\\s*(天|日|周|星期|个月|月)");
    private static final Pattern DATE = Pattern.compile("(?<![\\d-])(?:(\\d{4})[年/-])?(\\d{1,2})[月/-](\\d{1,2})(?!\\d)[日号]?");
    private static final Pattern MONTH = Pattern.compile("(?<!\\d)(?:(\\d{4})年)?(1[012]|0?[1-9])月(?!\\d)");
    private static final Pattern PERIOD = Pattern.compile("今天|今日|昨天|昨日|前天|本周|这周|上周|上星期|上个星期|本月|这个月|上个月|上月|最近|近期|近来|这几天");
    private static final Pattern REQUEST = Pattern.compile("摘要|总结|汇总|概括|梳理|分析|值得注意|需要注意|重要通知|重要消息|重要的事|要紧|需要处理|需要关注");
    private static final Pattern KEY = Pattern.compile("[“「\"]([^”」\"\\n]{1,40})[”」\"]|(?:关键词|关键字|包含|含有|提到)\\s*[:：]?\\s*([^\\s，。？?、“「\"]{1,32})");

    static boolean wantsSummary(String text) {
        boolean timed = MONTH.matcher(text).find() || DAYS.matcher(text).find() || PERIOD.matcher(text).find() || DATE.matcher(text).find();
        boolean sms = text.contains("短信") || text.contains("收件箱");
        return (REQUEST.matcher(text).find() && (timed || sms || text.equals("摘要") || text.equals("总结")))
                || (sms && (timed || KEY.matcher(text).find()))
                || (timed && text.matches(".*(还款|账单|消费|支出|收入|扣费|订阅|自动续费|花了|转账|异常登录|快递|取件|收支|包裹|话费|流量|预约|行程).*"));
    }

    private static final String[] TOPICS = {
        "快递|取件|取货|包裹|物流|驿站|自提|提货",
        "自动续费|订阅|续费|续订|代扣",
        "还款|账单|应还|到期还|逾期",
        "消费|支出|花了|支付|扣费|扣款|转出|转账",
        "收入|入账|工资|转入|退款",
        "银行|收支|银行卡|信用卡|借记卡|余额",
        "安全预警|异常登录|登录异常|异地登录|账户异常|异常交易|交易异常",
        "验证码|动态码|登录码|校验码",
        "话费|欠费|套餐|流量",
        "行程|航班|车票|预约|出行|预订"
    };

    final long start, end;
    private final Pattern topic;
    final String keyword;
    private SummaryQuery(LocalDate first, LocalDate last, ZoneId zone, long now, String keyword, String question) {
        if (first.isAfter(last) || first.isAfter(Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) || first.plusDays(92).isBefore(last))
            throw new IllegalArgumentException("请指定不超过 93 天的有效日期范围");
        start = first.atStartOfDay(zone).toInstant().toEpochMilli();
        end = Math.min(now, last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1);
        this.keyword = keyword;
        StringBuilder terms = new StringBuilder();
        for (String topic : TOPICS) {
            if (Pattern.compile(topic).matcher(question).find()) {
                if (terms.length() > 0) terms.append('|');
                terms.append(topic);
                if (question.contains("收支")) terms.append("|入账|转出|转入|支出|扣款|收入|消费|还款");
            }
        }
        this.topic = terms.length() == 0 ? null : Pattern.compile(terms.toString());
    }

    private static int number(String n) {
        if (Character.isDigit(n.charAt(0))) return Integer.parseInt(n);
        String digits = "零一二三四五六七八九";
        n = n.replace('两','二');
        int tens = n.indexOf('十');
        if (tens < 0) return digits.indexOf(n);
        return (tens == 0 ? 1 : digits.indexOf(n.charAt(0))) * 10
                + (tens == n.length()-1 ? 0 : digits.indexOf(n.charAt(tens+1)));
    }

    private static LocalDate date(Matcher m, int year) {
        return LocalDate.of(m.group(1) == null ? year : Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
    }

    static SummaryQuery parse(String q, long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate first = today, last = today;
        Matcher days = DAYS.matcher(q);
        Matcher dates = DATE.matcher(q);
        Matcher month = MONTH.matcher(q);
        if (days.find()) {
            int n = number(days.group(1));
            if (n < 1 || n > 93) throw new IllegalArgumentException("请输入 1 到 93 天的范围");
            String unit = days.group(2);
            if (unit.endsWith("月")) first = today.minusMonths(n).plusDays(1);
            else first = today.minusDays((unit.equals("周") || unit.equals("星期") ? n * 7L : n) - 1);
        } else if (dates.find()) {
            first = date(dates, today.getYear());
            if (dates.group(1) == null && first.isAfter(today)) first = first.minusYears(1);
            last = first;
            if (dates.find()) {
                last = date(dates, first.getYear());
                if (dates.group(1) == null && last.isBefore(first)) last = last.plusYears(1);
            }
        } else if (month.find()) {
            first = LocalDate.of(month.group(1) == null ? today.getYear() : Integer.parseInt(month.group(1)),
                    Integer.parseInt(month.group(2)), 1);
            if (month.group(1) == null && first.isAfter(today)) first = first.minusYears(1);
            last = first.plusMonths(1).minusDays(1);
        } else if (q.contains("昨天") || q.contains("昨日")) first = last = today.minusDays(1);
        else if (q.contains("前天")) first = last = today.minusDays(2);
        else if (q.contains("上周") || q.contains("上星期") || q.contains("上个星期")) {
            first = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
            last = first.plusDays(6);
        } else if (q.contains("本周") || q.contains("这周")) {
            first = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        } else if (q.contains("上个月") || q.contains("上月")) {
            first = today.withDayOfMonth(1).minusMonths(1);
            last = today.withDayOfMonth(1).minusDays(1);
        } else if (q.contains("本月") || q.contains("这个月")) first = today.withDayOfMonth(1);
        else if (!q.contains("今天") && !q.contains("今日")) first = today.minusDays(6);
        Matcher key = KEY.matcher(q);
        String filter = "";
        if (key.find()) filter = key.group(1) != null ? key.group(1) :
                key.group(2).replaceFirst("(的短信|的消息|的通知|的记录|短信|吗)$", "");
        return new SummaryQuery(first, last, zone, now, filter, q);
    }

    boolean matches(String body) {
        return keyword.isEmpty() ? topic == null || topic.matcher(body).find() : body.contains(keyword);
    }
}
