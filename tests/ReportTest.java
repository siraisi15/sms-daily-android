package org.fossify.messages.daily;
import java.time.*;
import static org.fossify.messages.daily.Report.Kind.*;
public class ReportTest {
    static void check(String text, Report.Kind k) {
        assert Report.decide(text).kind == k : "Expected "+k;
    }
    public static void main(String[] args) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long now = Instant.parse("2026-12-29T04:00:00Z").toEpochMilli();
        Report r = new Report(now, zone);
        assert r.start == now - 43200000;
        r.add(1,r.start-1, "昨天");
        r.add(2,now+1, "未来");
        assert r.count == 0;
        r.add(3,now, "验证码 123456 快递");
        r.add(4,r.start, "驿站包裹");
        r.add(5,r.start+100, "凭取件码");
        assert r.count == 3 && r.latest == now && r.category.equals("验证码");
        assert r.focus==2 && r.groups.get(PICKUP).count==2 && r.groups.get(PICKUP).latest==r.start+100;
        Report y=new Report(now,zone,1), week=new Report(now,zone,2);
        assert y.end==r.start-1 && week.start==r.start-6L*86400000;
        y.add(6,r.start,"短信"); y.add(7,y.end,"昨天"); assert y.count==1;
        check(null,OTHER);
        check("Verification code 9876",OTP);
        check("风险提示 非本人 信用卡验证码 123456",OTP);
        check("银行旁驿站 取货码 1234",PICKUP);
        check("已取件 取件码 1234",LOGISTICS);
        check("快递正在派送",LOGISTICS);
        check("银行尾号账户 退货收入 余额",REFUND);
        check("银行尾号账户 还款支出 余额",OUT);
        check("收入 余额",IN);
        check("本期账单还款日",DUE);
        check("还款成功，下一还款日",PAID);
        check("还款失败",DUE);
        check("自动还款扣收失败",DUE);
        check("还款成功，仍需还款",DUE);
        check("信用卡还款人民币100元到账",PAID);
        check("快递已到店，请来取",PICKUP);
        check("银行旁快递已到，请取",PICKUP);
        check("快递拒收已退回",LOGISTICS);
        assert r.groups.get(PICKUP).received.size()==2;
        assert r.groups.get(PICKUP).received.get(4L)==r.start;
        assert !r.groups.get(PICKUP).received.containsKey(3L);
        assert r.groups.get(OTP).received.size()==1;
        assert y.groups.get(OTHER).received.containsKey(7L);
        r.add(8,r.start,"取件码");
        assert r.groups.get(PICKUP).received.size()==3;
        check("流量已用尽，流量包优惠，回复退订",DATA);
        check("欠费停机 请缴费",BILL);
        check("缴费成功",TEL);
        check("来电提醒",CALL);
        check("账单分期优惠券，拒收回复",ADS);
        check("预约成功",PLAN);
        check("账户异常登录",SECURITY);
        check("交管12123",ALERT);
        check("退订成功",SERVICE);
        check("银行业务",FINANCE);
        check("123456",OTHER);
        System.out.println("Report tests passed");
    }
}
