package org.fossify.messages.daily;

import java.time.*;
import java.util.*;

public class AssistantV5Test {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final long NOW = Instant.parse("2026-12-30T04:00:00Z").toEpochMilli();
    private static int count;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
    }
    private static void range(String question, String start, String end) {
        check(AssistantIntents.route(question) == AssistantIntents.Kind.SUMMARY, question);
        SummaryQuery q = SummaryQuery.parse(question, NOW, ZONE);
        check(q.start == LocalDate.parse(start).atStartOfDay(ZONE).toInstant().toEpochMilli(), start);
        check(q.end == (end.isEmpty() ? NOW : LocalDate.parse(end).atStartOfDay(ZONE).toInstant().toEpochMilli()-1), end);
    }
    public static void main(String[] args) {
        range("近一周摘要", "2026-12-24", "");
        range("最近7天有什么值得注意的事", "2026-12-24", "");
        range("近三天短信", "2026-12-28", "");
        range("上周的账单", "2026-12-21", "2026-12-28");
        range("今天的短信摘要", "2026-12-30", "");
        range("昨天的消费", "2026-12-29", "2026-12-30");
        range("本月短信摘要", "2026-12-01", "");
        range("11月的短信摘要", "2026-11-01", "2026-12-01");
        range("上个月的短信", "2026-11-01", "2026-12-01");
        range("12月1日至12月5日短信摘要", "2026-12-01", "2026-12-06");
        range("2026-12-16的短信", "2026-12-16", "2026-12-17");
        SummaryQuery q = SummaryQuery.parse("近一周包含“超市”的短信", NOW, ZONE);
        check(q.matches("超市消费") && !q.matches("旅馆消费"), "quoted keyword");
        q = SummaryQuery.parse("昨天有哪些快递", NOW, ZONE);
        check(q.matches("取件码12345") && !q.matches("银行入账"), "topic limits scope");
        for (String body : List.of("【测试】您的验证码是 123456，5分钟内有效。", "登录码：８１７２。", "Your verification code is 123456.", "OTP 456123", "667788 是您的验证码")) {
            check(OtpPolicy.eligible(body), body);
        }
        for (String body : List.of("【丰巢】验证码 515255，快递已到", "您的取件码 485613", "请不要泄露验证码", "验证码 123456，账户异常", "OTP 551288 pickup code", "验证码 123456789", "账户余额 8888 元", "验证码 1258 预约成功", "优惠验证码123456，退订回复T")) {
            check(!OtpPolicy.eligible(body), body);
        }
        check(AssistantIntents.route("聊天") == AssistantIntents.Kind.ASK, "no implicit inbox for plain chat");
        check(AssistantIntents.route("自提码 72-8041 是什么") == AssistantIntents.Kind.ASK, "not a date");
        check(OtpPolicy.DELAY == 300000L, "5 minutes");
        String card = "尾号1234，卡号6222****1234，余额1,200.35元。商户星光超市。";
        String raw = card + "账号 6222 0233 0012 3489 89，身份证 12345619980101999X。";
        List<SmsRecord> list = List.of(new SmsRecord(1, NOW, raw),
                new SmsRecord(2, NOW-1000, "【驿站】请到东门2号柜取件，取件码72-8041"),
                new SmsRecord(3, NOW-2000, "Your pickup code is 557283"),
                new SmsRecord(4, NOW-3000, "登录码123456"),
                new SmsRecord(5, NOW-9*86400000L, "OUTSIDE"));
        Report r = new Report(NOW,ZONE,2);
        for (boolean filter : List.of(true,false)) {
            SmsSanitizer.Payload p = SmsSanitizer.summary(r,list,"近一周摘要",ZONE,true,filter);
            check(p.included==3 && p.total==4, "correct record count");
            for (String part : List.of(card,"东门2号柜","2026-12-24","2026-12-30","12:00","近一周摘要")) check(p.text.contains(part),part);
            for (String secret : List.of("3489","19980101","557283","8041","123456","OUTSIDE")) check(!p.text.contains(secret), secret);
        }
        List<SmsRecord> many = new ArrayList<>();
        for(int i=0;i<110;i++) many.add(new SmsRecord(i,NOW-i,"普通通知"));
        check(SmsSanitizer.summary(r,many,NOW,ZONE,true,true).included==100,"bounded count");
        System.out.println("AssistantV5Test passed: "+count+" checks");
    }
}
