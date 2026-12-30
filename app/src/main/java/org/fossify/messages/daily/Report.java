package org.fossify.messages.daily;

import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

final class Report {
    enum Kind {
        SECURITY("安全预警","核实异常操作"),
        DUE("账单待核对","核对还款日与应还状态"),
        BILL("缴费提醒","查看欠费或停机提示"),
        PICKUP("取件提醒","查看取件地点与时限"),
        DATA("流量预警","核对套餐剩余量"),
        PLAN("预约与出行","确认时间或行程变更"),
        ALERT("公共提醒","查看预警或交管信息"),
        OUT("支出与转出"), IN("收入与入账"), REFUND("退款与退货入账"),
        PAID("还款回执"), FINANCE("其他银行与账单"),
        LOGISTICS("物流进度"), CALL("来电与留言"), TEL("通信服务"),
        SERVICE("其他通知"), OTP("验证码"), ADS("疑似推广"), OTHER("未归类");
        final String title, task;
        Kind(String title) { this(title,null); }
        Kind(String title,String task) { this.title=title; this.task=task; }
    }
    static final class Bucket {
        int count;
        long latest = -1;
        final Map<Long,Long> received = new LinkedHashMap<>();
        final Set<String> reasons = new LinkedHashSet<>();
    }
    final EnumMap<Kind,Bucket> groups = new EnumMap<>(Kind.class);
    final long start, end;
    final ZoneId zone;
    int count, focus;
    long latest = -1;
    String category = "";
    Report(long now, ZoneId zone) { this(now,zone,0); }
    Report(long now, ZoneId zone, int mode) {
        this.zone = zone;
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        start = today.minusDays(mode == 2 ? 6 : mode).atStartOfDay(zone).toInstant().toEpochMilli();
        end = mode == 1 ? today.atStartOfDay(zone).toInstant().toEpochMilli()-1 : now;
    }
    Report(ZoneId zone, long start, long end) {
        this.zone = zone;
        this.start = start;
        this.end = end;
    }
    /** Calendar month containing now, from local midnight on day one through now. */
    static Report month(long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        return new Report(zone, today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli(), now);
    }
    /** Whole inbox snapshot; used only for local cleanup candidates. */
    static Report all(long now, ZoneId zone) {
        return new Report(zone, 0, now);
    }
    void add(long id, long time, String body) {
        if (time < start || time > end) return;
        Decision d = decide(body);
        Bucket g = groups.get(d.kind);
        if (g == null) groups.put(d.kind, g = new Bucket());
        g.count++;
        g.received.put(id, time);
        g.latest = Math.max(g.latest, time);
        g.reasons.add(d.reason);
        count++;
        if (d.kind.task != null) focus++;
        if (time > latest) {
            latest = time;
            category = d.kind.title;
        }
    }

    // Keep only predefined explanations. Never retain matched text or sender details.
    static final class Decision {
        final Kind kind;
        final String reason;
        Decision(Kind k, String r) { kind=k; reason=r; }
    }
    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }
    private static final Pattern EN_CODE = Pattern.compile("\\b(otp|verification code|security code|one.time password)\\b");
    private static final Pattern PAID = Pattern.compile("还款.{0,10}(已到账|已入账|成功到账)|已成功还款|已全额还清");
    static Decision decide(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new Decision(Kind.OTHER,"无可识别内容");
        String s = raw.toLowerCase(Locale.ROOT).replaceAll("[\\s　]+"," ");
        if (has(s,"验证码","动态密码","动态码","校验码","验证代码","短信口令","一次性密码") || EN_CODE.matcher(s).find())
            return new Decision(Kind.OTP,"身份验证");
        if (has(s,"异常登录","登录异常","异地登录","账户已冻结","账户异常","异常交易","交易异常","疑似被骗","反诈预警","涉嫌诈骗","密码已修改"))
            return new Decision(Kind.SECURITY,"账户异常或安全提示");
        boolean parcel = has(s,"快递","快件","包裹","驿站","取件","取货","提货","丰巢");
        if (parcel && has(s,"已取走","已取件","取件成功","已领取","已取出","已提取","已退回","已取货","已拒收","已被取走"))
            return new Decision(Kind.LOGISTICS,"已取或退回");
        if (has(s,"取件码","取货码","提货码","凭码取","待取件","请取件","请取货"))
            return new Decision(Kind.PICKUP,"取件或取货提示");
        if ((has(s,"还款","代扣") && has(s,"失败","未成功","尚欠","未还清","剩余欠款")) || has(s,"还款失败","扣款失败","还款逾期","仍需还款","剩余应还","尚未还款","还款未成功"))
            return new Decision(Kind.DUE,"还款或扣款需核实");
        if ((has(s,"还款人民币","还款金额") && has(s,"到账","入账","成功") && !has(s,"预计","尚未","未到账")) || has(s,"还款成功","还款已到账","已还清","已全额还款","还款到账","已还款","还款入账","无需还款") || PAID.matcher(s).find())
            return new Decision(Kind.PAID,"还款结果");
        if (has(s,"退货","退款","退回款项","冲正") && has(s,"收入","入账","到账","已退回","退款成功","退回至"))
            return new Decision(Kind.REFUND,"退货或退款结果");
        if (has(s,"支出","转出","扣款成功","转账成功","已扣款") || (has(s,"消费") && has(s,"信用卡","尾号","余额") && !has(s,"分期","优惠","退订","拒收","账单")))
            return new Decision(Kind.OUT,"支出、消费或转出");
        if (has(s,"收入","转入","工资入账") && has(s,"余额","尾号","银行","入账"))
            return new Decision(Kind.IN,"银行入账");
        if ((has(s,"还款") && has(s,"请及时","应还","请于","逾期未还")) || has(s,"还款日","本期应还","应还金额","最低还款","请还款","按时还款","待还款","已逾期","还款提醒","到期还款"))
            return new Decision(Kind.DUE,"还款日或应还提示");
        if (has(s,"缴费成功","充值成功","已复机","恢复开机","已缴清"))
            return new Decision(Kind.TEL,"充值或缴费结果");
        if (has(s,"欠费","即将停机","停机提醒","请及时缴费","催缴","待缴费","缴费提醒","余额不足"))
            return new Decision(Kind.BILL,"欠费或余额提示");
        if (has(s,"应急预警","气象预警","暴雨预警","台风预警","交通违法","交管12123","违章","紧急通知"))
            return new Decision(Kind.ALERT,"公共服务提示");
        if (has(s,"预约成功","预约提醒","预约取消","挂号成功","就诊提醒","航班","列车","检票","乘车提醒","入住提醒","预订成功","车票改签"))
            return new Decision(Kind.PLAN,"预约或行程信息");
        if (parcel && ((has(s,"已到","到店") && has(s,"取")) || has(s,"来取","驿站","代收","存放","请凭","尽快取","领取","待取","已到达")) && !has(s,"上门取件","预约取件"))
            return new Decision(Kind.PICKUP,"驿站或代收");
        if (parcel && !has(s,"退订","优惠","拒收回复"))
            return new Decision(Kind.LOGISTICS,"物流状态");
        if (has(s,"流量") && has(s,"已用尽","即将用尽","已超出","即将耗尽","已耗尽","流量不足","流量预警"))
            return new Decision(Kind.DATA,"用量接近或超过上限");
        if (has(s,"退订成功","开通成功","订购成功","成功订购","成功开通","已退订","取消成功","业务办理成功"))
            return new Decision(Kind.SERVICE,"业务办理结果");
        if (has(s,"退订","拒收请","拒收回","回t退","回复td","限时抢","专享优惠","优惠券","限时优惠","满减","特惠","领取福利")
                || (has(s,"拒收") && has(s,"回复","回t","回r","优惠","活动")))
            return new Decision(Kind.ADS,"退订提示或促销用语");
        if (has(s,"来电提醒","未接来电","来电信息","留言","漏话","给您来电"))
            return new Decision(Kind.CALL,"来电或留言");
        if (has(s,"流量","套餐","话费","宽带","中国移动","中国电信","中国联通","充值","通话时长"))
            return new Decision(Kind.TEL,"话费或套餐服务");
        if (has(s,"银行","信用卡","还款","账单","入账","转账","扣款","借记卡"))
            return new Decision(Kind.FINANCE,"其他账务信息");
        if (has(s,"提示","通知","提醒","成功","订单","申请","审核","服务","办理","发票","保单","预警","快讯","退款"))
            return new Decision(Kind.SERVICE,"一般业务通知");
        return new Decision(Kind.OTHER,"未匹配现有规则");
    }
}
