package org.fossify.messages.daily;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Dependency-free regression tests. All messages, responses and keys in this file are synthetic. */
public class AssistantLogicTest {
    static int checks;

    static void ok(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    static void eq(Object expected, Object actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + " expected=" + expected + " actual=" + actual);
        }
    }

    static void rejects(Runnable action, String message) {
        try {
            action.run();
        } catch (RuntimeException expected) {
            checks++;
            return;
        }
        throw new AssertionError("Expected rejection: " + message);
    }

    public static void main(String[] args) throws Exception {
        jsonAndEndpoint();
        catalog();
        usage();
        intents();
        parcels();
        ledger();
        sanitizerAndPrompt();
        gateway();
        reportExtensions();
        System.out.println("AssistantLogicTest passed: " + checks + " checks");
    }

    static void jsonAndEndpoint() {
        Object parsed = AssistantJson.parse("{\"a\":[1,-2,3.5,true,null,\"x\\n\\u4e2d\"],\"b\":{}}");
        Map<String, Object> map = AssistantJson.map(parsed);
        List<Object> list = AssistantJson.list(map.get("a"));
        eq(1L, list.get(0), "json int");
        eq(-2L, list.get(1), "json negative");
        eq("x\n中", list.get(5), "json escapes");
        eq("{\"a\":\"q\\\"\\\\\"}", AssistantJson.stringify(mapOf("a", "q\"\\")), "json writer");
        rejects(() -> AssistantJson.parse("{\"a\":1} trailing"), "trailing json");
        rejects(() -> AssistantJson.parse("{\"a\":}"), "broken json");
        eq(42L, AssistantJson.nonNegativeLong(42L), "non-negative long");
        eq(null, AssistantJson.nonNegativeLong(-1L), "negative token");
        eq(null, AssistantJson.nonNegativeLong("42"), "string token");

        eq("https://api.example.com/v1", Endpoint.normalize(" https://api.example.com/v1/// "), "normalize slash");
        eq("https://api.example.com", Endpoint.normalize("https://api.example.com/"), "root slash");
        eq("https://api.example.com:8443/v1/models", Endpoint.join("https://api.example.com:8443/v1", "/models"), "join path");
        for (String bad : new String[]{"http://api.example.com", "ftp://api.example.com", "https://u:p@api.example.com",
                "https://api.example.com/?x=1", "https://api.example.com/#x", "https://api.example.com/chat/completions",
                "https://api.example.com/models", "https://api.example.com/v1/../x", "https:///missing",
                "https://api.example.com/a b", "/relative"}) {
            rejects(() -> Endpoint.normalize(bad), "endpoint " + bad);
        }
        eq("deepseek\nhttps://api.deepseek.com", Endpoint.binding("deepseek", "https://api.deepseek.com/"), "binding");
        ok(!Endpoint.binding("deepseek", "https://api.deepseek.com").equals(
                Endpoint.binding("deepseek", "https://other.example.com")), "binding changes with host");
    }

    static void catalog() {
        ModelCatalog.Provider deepseek = ModelCatalog.provider(ModelCatalog.DEEPSEEK);
        ModelCatalog.Provider openai = ModelCatalog.provider(ModelCatalog.OPENAI);
        ok(deepseek != null && openai != null, "both providers");
        ok(ModelCatalog.model(deepseek, "deepseek-flash") != null, "verified deepseek-flash");
        ok(ModelCatalog.model(deepseek, "deepseek-v4-pro") != null, "verified deepseek-v4-pro");
        eq(null, ModelCatalog.model(deepseek, "deepseek-chat"), "retired id not accepted");
        eq(null, ModelCatalog.model(deepseek, "deepseek-reasoner"), "retired id not accepted");
        eq(null, ModelCatalog.model(deepseek, "deepseek-v4-flash"), "retired id not accepted");
        for (String id : new String[]{"gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna"})
            ok(ModelCatalog.model(openai, id) != null, "verified OpenAI id " + id);
        eq("2026-12-30", ModelCatalog.CHECKED_ON, "verification date visible");
    }

    static void usage() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long at = Instant.parse("2026-12-31T16:30:00Z").toEpochMilli();
        eq("2027-01", UsageLedger.monthKey(at, zone), "Shanghai crosses month");
        eq("2026-12", UsageLedger.monthKey(at, ZoneId.of("UTC")), "UTC still previous month");
        eq(null, UsageLedger.optionalAmount("", false), "empty rate");
        eq(BigDecimal.ZERO, UsageLedger.optionalAmount("0", true), "zero budget is a real value");
        eq(null, UsageLedger.optionalAmount(" ", false), "blank rate");
        for (String bad : new String[]{"-1", "1e3", "1,000", "abc", "1.123456789"})
            rejects(() -> UsageLedger.optionalAmount(bad, false), "bad rate " + bad);

        ModelCatalog.Provider deepseek = ModelCatalog.provider(ModelCatalog.DEEPSEEK);
        ModelPricing.Quote flash = ModelPricing.official(deepseek, "deepseek-flash");
        ok(flash != null && flash.official && "2026-12-30".equals(flash.checkedOn), "flash dated official quote");
        ok(ModelPricing.official(deepseek, "deepseek-v4-pro") != null, "v4 pro official quote");
        ok(ModelPricing.official(ModelCatalog.provider(ModelCatalog.OPENAI), "gpt-6-luna") == null,
                "OpenAI has no invented CNY reference");

        // Review's exact totals: input 1564 (256 cache hits, 1308 miss), output 261.
        long reviewAt = Instant.parse("2026-12-30T03:00:00Z").toEpochMilli();
        UsageLedger.Usage reviewUsage = new UsageLedger.Usage(1564, 261, 256);
        UsageLedger.CostRange official = ModelPricing.estimate(reviewUsage, flash);
        ok(official.priced, "official range is priced");
        eq(2357120L, official.lowNanos, "review all-off-peak = 0.00235712 CNY");
        eq(4714240L, official.highNanos, "review all-peak = 0.00471424 CNY");
        eq("¥0.00235712–¥0.00471424", UsageLedger.formatRange(official.lowNanos, official.highNanos),
                "range displayed with precise sub-cent values");
        eq("¥0.00235712–¥0.00471424", usageOneRange(flash, reviewUsage), "fixture agrees with direct calculation");
        eq("缓存命中 ¥0.02–0.04；未命中 ¥1–2；输出 ¥4–8（元 / 百万 tokens，空闲–高峰）",
                ModelPricing.describe(flash), "official tier description is explicit");

        UsageLedger.Record pricedRecord = new UsageLedger.Record(reviewAt, "deepseek", "deepseek-flash",
                1564, 261, 256, false, true, official.lowNanos, official.highNanos, flash.id);
        UsageLedger.Record roundtrip = UsageLedger.Record.decode(pricedRecord.encode());
        ok(roundtrip != null, "record decode");
        eq(1564L, roundtrip.inputTokens, "roundtrip input");
        eq(256L, roundtrip.cachedTokens, "roundtrip cached");
        eq(official.lowNanos, roundtrip.costLowNanos, "roundtrip locked low amount");
        eq(official.highNanos, roundtrip.costHighNanos, "roundtrip locked high amount");
        eq(flash.id, roundtrip.pricingId, "roundtrip pricing version");
        eq(null, UsageLedger.Record.decode("v1;garbage"), "unknown record format ignored");

        UsageLedger.Summary one = UsageLedger.summarize(List.of(pricedRecord), 0, null);
        eq(1L, one.successes, "one success");
        eq(1L, one.pricedSuccesses, "one priced success");
        eq(1308L, one.uncachedInputTokens(), "cache miss input derived from returned input minus hits");
        eq("¥0.00235712–¥0.00471424", UsageLedger.costDisplay(one, true), "summary shows range");
        eq(UsageLedger.BudgetState.UNSET, UsageLedger.budgetState(one, ""), "no budget");
        eq(UsageLedger.BudgetState.OK, UsageLedger.budgetState(one, "0.01"), "budget above upper bound");
        eq(UsageLedger.BudgetState.REACHED, UsageLedger.budgetState(one, "0.00471424"), "upper bound equal blocks");
        eq(UsageLedger.BudgetState.REACHED, UsageLedger.budgetState(one, "0.003"), "upper bound over budget blocks");
        eq(UsageLedger.BudgetState.ZERO, UsageLedger.budgetState(one, "0"), "zero budget blocks");

        // Same historical tokens under a changed rate must not move the old locked amount.
        ModelPricing.Quote changed = ModelPricing.custom(new ModelPricing.Rates(
                new BigDecimal("0.001"), new BigDecimal("0.1"), new BigDecimal("0.4")));
        UsageLedger.CostRange newer = ModelPricing.estimate(reviewUsage, changed);
        ok(newer.highNanos < official.lowNanos, "changed custom rate would cost less if repriced");
        UsageLedger.Record second = new UsageLedger.Record(reviewAt + 1000, "deepseek", "deepseek-flash",
                1564, 261, 256, false, newer.priced, newer.lowNanos, newer.highNanos, changed.id);
        UsageLedger.Summary twoRecords = UsageLedger.summarize(List.of(pricedRecord, second), 0, null);
        eq(pricedRecord.costHighNanos + newer.highNanos, twoRecords.costHighNanos,
                "totals sum each record's own snapshot, not one current rate");
        ok(twoRecords.costLowNanos != newer.lowNanos * 2L, "old record was not repriced");
        eq(UsageLedger.BudgetState.REACHED, UsageLedger.budgetState(twoRecords, "0.001"),
                "budget uses locked high snapshot, not new cheaper rate");
        eq(UsageLedger.formatNanos(newer.lowNanos), UsageLedger.formatRange(newer.lowNanos, newer.highNanos),
                "custom fixed rate formats as one amount");

        UsageLedger.Record missing = new UsageLedger.Record(reviewAt + 2000, "deepseek", "deepseek-flash",
                0, 0, 0, true, false, 0, 0, "");
        UsageLedger.Summary missingSummary = UsageLedger.summarize(List.of(missing), 0, null);
        eq(1L, missingSummary.missingUsage, "missing usage counted distinctly");
        eq(1L, missingSummary.unpricedSuccesses, "missing usage remains unpriced");
        eq("未知", UsageLedger.costDisplay(missingSummary, true), "missing usage cost unknown");
        eq(UsageLedger.BudgetState.UNPRICED, UsageLedger.budgetState(missingSummary, "10"),
                "unpriced usage blocks a positive budget");
        UsageLedger.Summary partial = UsageLedger.summarize(List.of(pricedRecord, missing), 1, null);
        eq("¥0.00235712–¥0.00471424 + 未知", UsageLedger.costDisplay(partial, true),
                "partial priced data shows range plus unknown");
        eq(3L, partial.requests(), "requests = two successes + one failure");

        UsageLedger.Bucket legacy = new UsageLedger.Bucket();
        legacy.success(new UsageLedger.Usage(1000000, 0, 0));
        legacy.failure();
        UsageLedger.Summary legacyOnly = UsageLedger.summarize(List.of(), 0, legacy);
        ok(legacyOnly.legacyPresent && legacyOnly.hasUnpriced(), "legacy aggregate marked unknown");
        eq("未知", UsageLedger.costDisplay(legacyOnly, true), "legacy tokens are not repriced");
        eq(UsageLedger.BudgetState.UNPRICED, UsageLedger.budgetState(legacyOnly, "1"),
                "legacy aggregate cannot satisfy a budget");
        eq(null, UsageLedger.estimate(legacy, "2", "4"), "deprecated repricing helper returns no number");
        eq(UsageLedger.BudgetState.UNPRICED, UsageLedger.budgetState(legacy, "1", "2", "4"),
                "deprecated helper refuses to reprice legacy");
        eq(UsageLedger.encode(legacy), UsageLedger.encode(UsageLedger.decode(UsageLedger.encode(legacy))),
                "legacy storage roundtrip");
        eq(0L, UsageLedger.decode("garbage;;=x").requests(), "bad legacy storage decodes empty");

        eq("未知", UsageLedger.formatMoney(null), "unknown money text");
        eq("¥0.0018", UsageLedger.formatMoney(new BigDecimal("0.0018")), "small money precision");
        eq("¥0.00", UsageLedger.formatMoney(BigDecimal.ZERO), "real zero money");
        eq("¥1234.50", UsageLedger.formatMoney(new BigDecimal("1234.5")).replace(",", ""), "money decimals");
        eq("¥0.00", UsageLedger.costDisplay(UsageLedger.summarize(List.of(), 0, null), true), "no calls priced zero");
        eq("¥0.00", UsageLedger.costDisplay(UsageLedger.summarize(List.of(), 0, null), true), "zero usage exact");
        eq("未知", UsageLedger.costDisplay(UsageLedger.summarize(List.of(), 0, null), false),
                "no active price => unknown even without calls");
        ok(UsageLedger.allowed(UsageLedger.BudgetState.UNSET), "unset budget allowed");
        ok(UsageLedger.allowed(UsageLedger.BudgetState.OK), "OK budget allowed");
        ok(!UsageLedger.allowed(UsageLedger.BudgetState.ZERO), "zero budget blocks");
        ok(!UsageLedger.allowed(UsageLedger.BudgetState.UNPRICED), "unpriced budget blocks");
        ok(!UsageLedger.allowed(UsageLedger.BudgetState.REACHED), "reached budget blocks");
    }

    static String usageOneRange(ModelPricing.Quote quote, UsageLedger.Usage usage) {
        UsageLedger.CostRange c = ModelPricing.estimate(usage, quote);
        return UsageLedger.formatRange(c.lowNanos, c.highNanos);
    }

    static final class UsageModelFixture {
        static UsageLedger.Record record(String provider, String model, long at, long input, long output,
                                         long cached, ModelPricing.Quote quote) {
            long hit = Math.min(cached, input);
            long miss = input - hit;
            UsageLedger.CostRange c = ModelPricing.estimate(new UsageLedger.Usage(input, output, cached), quote);
            return new UsageLedger.Record(at, provider, model, input, output, cached, false,
                    c.priced, c.lowNanos, c.highNanos, quote == null ? "" : quote.id);
        }
    }
    static void intents() {
        eq(AssistantIntents.Kind.SUMMARY, AssistantIntents.route("总结今日短信"), "summary shortcut");
        eq(AssistantIntents.Kind.SUMMARY, AssistantIntents.route("总结今天的短信"), "summary phrasing");
        eq(AssistantIntents.Kind.PARCELS, AssistantIntents.route("查询快递"), "parcel shortcut");
        eq(AssistantIntents.Kind.PARCELS, AssistantIntents.route("今天有没有快递"), "parcel phrasing before summary");
        eq(AssistantIntents.Kind.LEDGER, AssistantIntents.route("本月收支"), "ledger shortcut");
        eq(AssistantIntents.Kind.LEDGER, AssistantIntents.route("这个月花了多少钱"), "ledger phrasing");
        eq(AssistantIntents.Kind.CLEANUP, AssistantIntents.route("智能清理"), "cleanup shortcut");
        eq(AssistantIntents.Kind.CLEANUP, AssistantIntents.route("帮我清理验证码短信"), "cleanup phrasing");
        eq(AssistantIntents.Kind.SUMMARY, AssistantIntents.route("哪条短信提到安全预警？"), "search scoped messages");
        eq(AssistantIntents.Kind.ASK, AssistantIntents.route("   "), "blank");
        ok(AssistantIntents.local(AssistantIntents.Kind.SUMMARY), "summary is local loaded");
        ok(!AssistantIntents.local(AssistantIntents.Kind.ASK), "ask is not a local query");
        ok(AssistantIntents.localQuery(AssistantIntents.Kind.PARCELS)
                && AssistantIntents.localQuery(AssistantIntents.Kind.LEDGER)
                && AssistantIntents.localQuery(AssistantIntents.Kind.CLEANUP),
                "parcels/ledger/cleanup are local-query history kinds");
        ok(!AssistantIntents.localQuery(AssistantIntents.Kind.SUMMARY)
                && !AssistantIntents.localQuery(AssistantIntents.Kind.ASK)
                && !AssistantIntents.localQuery(null), "summary/ask are not local-query histories");
    }

    static SmsRecord sms(long id, long date, String body) {
        return new SmsRecord(id, date, body);
    }

    static void parcels() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long now = Instant.parse("2026-12-30T08:00:00Z").toEpochMilli();
        ArrayList<SmsRecord> records = new ArrayList<>();
        records.add(sms(1, now - 1000, "【丰巢智能柜】您的快递已到东门2号柜，取件码83-2056，请及时取件。"));
        records.add(sms(2, now - 2000, "【菜鸟驿站】您的包裹已到小区南门店，取件码：5-12-309，请尽快领取。"));
        records.add(sms(3, now - 3000, "【丰巢】凭取件码 123456 到东区丰巢柜取件。"));
        records.add(sms(4, now - 4000, "温馨提示：您的包裹已放至东门快递柜，取件码为A1-2345。"));
        records.add(sms(5, now - 5000, "【圆通速递】您的快件已取走，取件码 12-34。"));
        records.add(sms(6, now - 6000, "快递已经到达，请到菜鸟驿站领取，取件码 987654。"));
        records.add(sms(7, now - 7000, "【京东快递】您的快递已到，取件码 123456，请到自提点取件。"));
        records.add(sms(8, now - 8000, "【顺丰速运】您的快件已到达港口路营业点，凭取件码 4321 领取。"));
        List<ParcelParser.Parcel> result = ParcelParser.parse(records);
        eq(7, result.size(), "completed pickup notice excluded, seven remain");
        eq(now - 1000, result.get(0).date, "newest first");
        eq("丰巢智能柜", result.get(0).location, "brand normalized");
        eq("东门2号柜", result.get(0).detail, "detail");
        eq("83-2056", result.get(0).code, "code with dash");
        eq("菜鸟驿站", result.get(1).location, "second brand");
        eq("小区南门店", result.get(1).detail, "second detail");
        eq("5-12-309", result.get(1).code, "second code");
        eq("丰巢智能柜", result.get(2).location, "third brand");
        eq("东区丰巢柜", result.get(2).detail, "third detail from code-then-to");
        eq("123456", result.get(2).code, "third code");
        eq("取件提醒", result.get(3).location, "unknown brand fallback");
        eq("东门快递柜", result.get(3).detail, "generic detail");
        eq("A1-2345", result.get(3).code, "alnum code");
        eq("菜鸟驿站", result.get(4).location, "fourth brand from body");
        eq("987654", result.get(4).code, "fourth code");
        eq("自提点", result.get(5).detail, "fifth detail");
        eq("港口路营业点", result.get(6).detail, "sixth detail");
        ok(!result.toString().contains("12-34"), "taken parcel not included as pickup notice");
        for (ParcelParser.Parcel parcel : result)
            ok((parcel.code + "|" + parcel.detail + "|" + parcel.location).length() < 100, "bounded card fields");
        eq("", ParcelParser.extractCode("取件码已发送到您的手机"), "no code after prose");
        eq("", ParcelParser.extractCode("取件码：请查看"), "no code in words");
        eq("83-2056", ParcelParser.extractCode("取件码：【83-2056】"), "bracket code");
        ok(!ParcelParser.redactPickupCodes("请在取件码：83-2056 后到东门").contains("83-2056"), "redact code");
        eq("今天 16:00", ParcelParser.timeLabel(now, now, zone), "today label");
        eq("昨天 16:00", ParcelParser.timeLabel(now - 86400000L, now, zone), "yesterday label");
        ok(ParcelParser.timeLabel(now - 3 * 86400000L, now, zone).startsWith("12月27日"), "older label");
        ok(ParcelParser.looksLikePickupData("凭取件码 12-34 领取"), "pickup signal");
        ok(!ParcelParser.looksLikePickupData("今天开会通知"), "not pickup");
    }

    static void ledger() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long now = Instant.parse("2026-12-30T08:00:00Z").toEpochMilli();
        ArrayList<SmsRecord> records = new ArrayList<>();
        records.add(sms(1, now - 1000, "【招商银行】您尾号1234的信用卡12月30日消费人民币88.50元，余额人民币2,000.00元。"));
        records.add(sms(2, now - 2000, "【工商银行】您尾号5678账户12月5日收入人民币5000.00元，余额人民币5000.00元。"));
        records.add(sms(3, now - 3000, "【建设银行】您尾号9012账户12月10日退款人民币19.90元已退回至余额。"));
        records.add(sms(4, now - 4000, "【招商银行】您尾号1234的信用卡12月11日还款人民币1000.00元到账。"));
        records.add(sms(5, now - 5000, "【招商银行】本期应还人民币1000.00元，最低还款人民币100.00元。"));
        records.add(sms(6, now - 6000, "【工商银行】您尾号5678账户余额人民币5000.00元。"));
        records.add(sms(7, now - 7000, "您的账户今日消费人民币35.60元，余额人民币9,000.00元。"));
        records.add(sms(8, now - 8000, "【农业银行】您尾号7777账户余额人民币8,000.00元，今日消费人民币20.00元。"));
        records.add(sms(9, now - 9000, "【中国银行】您尾号8888的信用卡消费人民币100美元。"));
        records.add(sms(10, now - 10000, "【某银行】消费人民币5万元，优惠活动火热进行中。"));
        LedgerParser.Summary summary = LedgerParser.parse(records);
        eq(6, summary.entries.size(), "settled CNY messages recognized: 4 OUT + 2 IN");
        eq(500000L + 1990L, summary.incomeCents, "income includes refund");
        eq(8850L + 3560L + 2000L, summary.expenseCents, "expense totals");
        eq(2, summary.incomeCount, "income count");
        eq(3, summary.expenseCount, "expense count");
        eq(1, summary.repaymentCount, "repayment receipt tracked separately");
        eq("招商银行", summary.entries.get(0).bank, "bank from bracket");
        eq("支出", summary.entries.get(0).label, "out label");
        eq(8850L, summary.entries.get(0).amountCents, "cents");
        eq("+¥5,000.00", LedgerParser.signedAmountText(summary.entries.get(1)), "signed incoming text");
        eq("-¥88.50", LedgerParser.signedAmountText(summary.entries.get(0)), "signed spending text");
        eq(10000L, LedgerParser.extractAmountCents("余额人民币2000元，消费人民币100元"), "ignore balance amount");
        eq(-1L, LedgerParser.extractAmountCents("消费人民币12.345元"), "reject three decimals");
        eq(-1L, LedgerParser.extractAmountCents("消费人民币12万元"), "reject ten-thousand unit");
        eq(-1L, LedgerParser.extractAmountCents("消费100美元"), "reject foreign currency");
        eq(-1L, LedgerParser.extractAmountCents("本期应还人民币1000元"), "reject reminder amount");
        eq(1290L, LedgerParser.extractAmountCents("退款金额为￥12.90"), "accept decimal yen symbol");
        eq(2000L, LedgerParser.extractAmountCents("消费２０元"), "full-width digits");
        eq("本月无可用记录", LedgerParser.parse(new ArrayList<>()).count() == 0 ? "本月无可用记录" : "bad", "empty ledger");
    }

    static void sanitizerAndPrompt() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long now = Instant.parse("2026-12-30T08:00:00Z").toEpochMilli();
        ArrayList<SmsRecord> records = new ArrayList<>();
        records.add(sms(1, now - 1000, "【招商银行】您尾号1234的信用卡12月30日消费人民币88.50元，余额人民币2,000.00元。客服13800138000 链接 https://bank.example/a"));
        records.add(sms(2, now - 2000, "【某银行】验证码 123456，请勿泄露，客服 138-0013-8000。"));
        records.add(sms(3, now - 3000, "【丰巢智能柜】您的快递已到东门2号柜，取件码83-2056，请及时取件。"));
        records.add(sms(4, now - 4000, "【商家】限时优惠券，退订回复T。"));
        records.add(sms(5, now - 5000, "账户异常登录，请立即核实，客服手机 13800138000。"));
        records.add(sms(6, now - 6000, "【快递】验证码 778899，凭取件码 66-8899 到南门驿站领取。"));
        Report report = new Report(now, zone);
        for (SmsRecord record : records) report.add(record.id, record.date, record.body);
        SmsSanitizer.Payload payload = SmsSanitizer.summary(report, records, now, zone, true, true);
        eq(6, payload.total, "total count");
        eq(4, payload.categorized, "four non-OTP records categorized");
        eq(2, payload.omittedOtp, "two OTP variants filtered");
        ok(payload.text.contains("【本机分类计数】"), "aggregate payload marker");
        ok(payload.text.contains("安全预警 1") && payload.text.contains("支出与转出 1")
                && payload.text.contains("取件提醒 1") && payload.text.contains("疑似推广 1"),
                "category counts retained");
        ok(!payload.categoriesLine.contains("验证码"), "filtered OTP category not counted");
        for (String kept : new String[]{"招商银行", "尾号1234", "88.50", "2,000.00", "东门2号柜",
                "退订回复T", "账户异常登录", "客服", "12月30日", "丰巢智能柜"})
            ok(payload.text.contains(kept), "summary keeps useful details: " + kept);
        for (String secret : new String[]{"13800138000", "138-0013-8000", "83-2056", "66-8899",
                "123456", "778899", "bank.example", "南门驿站"})
            ok(!payload.text.contains(secret), "summary must not contain: " + secret);
        eq(4, payload.included, "only non-OTP texts are included");
        SmsSanitizer.Payload maskedOff = SmsSanitizer.summary(report, records, now, zone, false, true);
        ok(!maskedOff.text.contains("13800138000"), "long mobile numbers always hidden");
        SmsSanitizer.Payload allowOtp = SmsSanitizer.summary(report, records, now, zone, true, false);
        eq(6, allowOtp.categorized, "filter_otp false keeps OTP records in category counts");
        eq(0, allowOtp.omittedOtp, "filter_otp false does not filter OTP category count");
        ok(allowOtp.categoriesLine.contains("验证码 2"), "OTP category count shown only when requested");
        ok(!allowOtp.text.contains("123456") && !allowOtp.text.contains("66-8899"),
                "even filter_otp off summary contains no codes");

        // Exact review samples: these variants must never survive the summary payload.
        String[][] reviewCases = {
                {"control", "【示例】验证码 481632，勿泄露", "481632"},
                {"login", "【示例】登录码为 481632，请勿转告他人。", "481632"},
                {"english", "Your sign-in code is 481632. Never share this code.", "481632"},
                {"pickup", "【门店】自提码 72-8041，请在营业时间内领取。", "72-8041"},
                {"phone", "【示例】联系电话：１３８００１３８０００", "１３８００１３８０００"}
        };
        for (String[] item : reviewCases) {
            ArrayList<SmsRecord> single = new ArrayList<>();
            single.add(sms(90, now, item[1]));
            Report one = new Report(now, zone);
            one.add(90, now, item[1]);
            SmsSanitizer.Payload p = SmsSanitizer.summary(one, single, now, zone, true, true);
            PromptBuilder.Prepared prepared = PromptBuilder.summary(p, "", true);
            ok(!prepared.user.contains(item[2]), "review sample absent: " + item[0]);
            ok(!prepared.user.contains(item[1]), "review raw body absent: " + item[0]);
        }
        ok(SensitiveContent.looksLikeOtp("登录码为 481632"), "login code independent OTP signal");
        ok(SensitiveContent.looksLikeOtp("Your sign-in code is 481632"), "English sign-in OTP signal");
        ok(SensitiveContent.looksLikePickup("自提码 72-8041"), "self-pickup code independent signal");
        eq("13800138000", SensitiveContent.normalizeWidth("１３８００１３８０００"), "full-width digits normalized");

        ok(SmsSanitizer.redactFreeText("热线400-123-4567，座机010-12345678，国外+1 415 555 0100", true, true)
                        .equals("热线[手机号已隐藏]，座机[手机号已隐藏]，国外[手机号已隐藏]"),
                "extra public phone formats masked");
        ok(SmsSanitizer.redactFreeText("联系电话：１３８００１３８０００", true, true)
                .equals("联系电话：[手机号已隐藏]"), "full-width phone masked");
        String askText = "这个验证码 481632 是干什么的？";
        eq(AssistantIntents.Kind.ASK, AssistantIntents.route(askText), "OTP question routes to ask");
        PromptBuilder.Prepared ask = PromptBuilder.ask(askText, "本月只有统计。", "", true);
        ok(!ask.user.contains("481632") && ask.user.contains("[验证码已隐藏]"), "ASK filters OTP digits by default");
        ok(!PromptBuilder.ask("登录码 481632 是什么", "", "", true).user.contains("481632"),
                "ASK filters login-code digits");
        ok(!PromptBuilder.ask("Your sign-in code is 481632. What does it mean?", "", "", true).user.contains("481632"),
                "ASK filters English sign-in code digits");
        PromptBuilder.Prepared askAll = PromptBuilder.ask("查一下手机13800138000的取件码 83-2056", "本月只有统计。", "", true, true);
        ok(askAll.user.contains("[手机号已隐藏]") && askAll.user.contains("[取件码已隐藏]"), "question redacted");
        ok(!askAll.user.contains("13800138000") && !askAll.user.contains("83-2056"), "question raw tokens absent");
        ok(askAll.user.contains("本月只有统计。"), "safe context included");
        ok(askAll.system.contains("没有") || askAll.system.contains("不具备"), "no-tools rules present");
        PromptBuilder.Prepared askPickup = PromptBuilder.ask("自提码 72-8041 在哪里？", "", "", true, true);
        ok(!askPickup.user.contains("72-8041"), "ASK filters self-pickup code");
        // Second recheck: manually typed codes must be scrubbed in both question and custom prompt.
        Object[][] manualCases = {
                {"pickup-reversed", "72-8041 是我的自提码吗？", new String[]{"72-8041", "8041"}},
                {"pickup-space", "自提码 72 8041 在哪里用？", new String[]{"72 8041", "8041"}},
                {"otp-alpha", "验证码 QWERTY 是什么？", new String[]{"QWERTY"}}
        };
        for (Object[] item : manualCases) {
            String name = (String) item[0];
            String text = (String) item[1];
            String[] secrets = (String[]) item[2];
            PromptBuilder.Prepared asQuestion = PromptBuilder.ask(text, "", "", true, true);
            for (String secret : secrets)
                ok(!asQuestion.user.contains(secret), "question hides code/segment " + name + ": " + secret);
            PromptBuilder.Prepared asPrompt = PromptBuilder.ask("普通问题", "", text, true, true);
            for (String secret : secrets)
                ok(!asPrompt.system.contains(secret), "prompt hides code/segment " + name + ": " + secret);
            PromptBuilder.Prepared summaryPrompt = PromptBuilder.summary(payload, text, true, true);
            for (String secret : secrets)
                ok(!summaryPrompt.system.contains(secret),
                        "summary prompt hides code/segment " + name + ": " + secret);
        }
        ok(PromptBuilder.ask("72-8041 是我的自提码吗？", "", "", true, true)
                        .user.contains("是我的自提码吗"),
                "question keeps ordinary wording around hidden code");
        ok(PromptBuilder.ask("自提码 72 8041 在哪里用？", "", "", true, true)
                        .user.contains("在哪里用"),
                "question keeps ordinary wording around segmented code");
        ok(PromptBuilder.ask("验证码 QWERTY 是什么？", "", "", true, true)
                        .user.contains("是什么"),
                "question keeps ordinary wording around letter code");
        String plainEnglish = "What is the verification code policy described in the manual?";
        PromptBuilder.Prepared plain = PromptBuilder.ask(plainEnglish, "", "Please keep this line.\n第二行保留", true, true);
        ok(plain.user.contains(plainEnglish), "ordinary English around an OTP phrase is not over-redacted");
        ok(plain.system.contains("Please keep this line.\n第二行保留"), "ordinary prompt and newlines are preserved");
        String multilineSecret = "第一行\n验证码 QWERTY 是什么？\n第三行，普通文字保留。";
        PromptBuilder.Prepared multilinePrompt = PromptBuilder.ask("你好", "", multilineSecret, true, true);
        ok(!multilinePrompt.system.contains("QWERTY"), "multiline custom prompt hides letter code");
        ok(multilinePrompt.system.contains("第一行\n") && multilinePrompt.system.contains("\n第三行"),
                "multiline custom prompt keeps paragraph breaks");
        ok(multilinePrompt.system.contains("是什么") && multilinePrompt.system.contains("普通文字保留"),
                "multiline custom prompt keeps ordinary text");
        for (int round = 0; round < 2; round++) {
            PromptBuilder.Prepared repeated = PromptBuilder.ask("第" + (round + 1) + "次提问", "",
                    "72-8041 是我的自提码吗？\n保留", true, true);
            ok(!repeated.user.contains("72-8041") && !repeated.system.contains("72-8041"),
                    "repeated requests sanitize question and prompt each time: round " + round);
        }
        ok(!PromptBuilder.ask("QWERTY 是验证码吗？", "", "", true, true).user.contains("QWERTY"),
                "prefix pure-letter OTP code hidden");
        ok(!PromptBuilder.ask("ABCD 是自提码吗？", "", "", true, true).user.contains("ABCD"),
                "prefix pure-letter pickup code hidden");
        eq("72-8041", ParcelParser.extractCode("【门店】自提码 72-8041，请领取"), "self-pickup code parsed locally");
        ok(ParcelParser.looksLikePickupData("菜鸟驿站通知：请于今晚前来领取"),
                "pickup place words always treated as local-only");

        SmsSanitizer.Payload sample = SmsSanitizer.summary(report, records, now, zone, true, true);
        PromptBuilder.Prepared emptyCustom = PromptBuilder.summary(sample, "", true);
        ok(emptyCustom.system.contains("不可信的数据"), "base instruction always present");
        ok(!emptyCustom.system.contains("用户自定义提示词"), "blank custom prompt keeps base behavior");
        eq(sample.text, emptyCustom.user, "preview and request share exact user text");
        PromptBuilder.Prepared withCustom = PromptBuilder.summary(sample, "请优先列出安全提醒，电话 13800138000", true, true);
        ok(withCustom.system.contains("用户自定义提示词"), "custom prompt appended");
        ok(withCustom.system.contains("请优先列出安全提醒"), "custom instruction present");
        ok(!withCustom.system.contains("13800138000"), "custom prompt also redacted");
        PromptBuilder.Prepared customOtp = PromptBuilder.summary(sample, "验证码 481632 请用星号；登录码 481632", true, true);
        ok(!customOtp.system.contains("481632"), "OTP in custom prompt is hidden");
        String multiline = "你是一只猫。\n第二行";
        ok(PromptBuilder.ask("hi", "", multiline, true).system.contains(multiline), "prompt paragraph newline preserved");
        ok(PromptBuilder.ask("第一行\n第二行", "", "", true, true).user.contains("第一行\n第二行"),
                "question newline preserved");
        eq("a\n\nb", SmsSanitizer.redactFreeText("a\r\n\r\nb", true, true), "blank paragraph preserved");
        eq(2000, SmsSanitizer.MAX_PROMPT_CHARS, "prompt UI limit constant");
        String longPrompt = "x".repeat(2001);
        ok(SmsSanitizer.redactFreeText(longPrompt, true, true).length() == 2001,
                "sanitizer does not silently truncate at 2000; UI enforces visible limit");
        ok(sample.text.contains("附最近 4 条脱敏正文"), "body count is explicit");

        eq(true, SecretPolicy.acceptableKey("sk-synthetic-test-key"), "synthetic key accepted");
        eq(false, SecretPolicy.acceptableKey("short"), "short key rejected");
        eq(false, SecretPolicy.acceptableKey("has space inside"), "space key rejected");
        eq(false, SecretPolicy.acceptableKey("sk-test-\nsecond-line"), "newline key rejected");
    }

    static Map<String, Object> mapOf(Object... pairs) {
        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return map;
    }

    static final class FakeTransport implements ModelGateway.Transport {
        String method, url, bearer, body;
        int status = 200;
        String response = "";
        IOException failure;
        int calls;

        @Override public ModelGateway.HttpResult send(String method, String url, String bearer, String body,
                                                       int connectTimeoutMs, int readTimeoutMs) throws IOException {
            calls++;
            this.method = method;
            this.url = url;
            this.bearer = bearer;
            this.body = body;
            if (failure != null) throw failure;
            return new ModelGateway.HttpResult(status, response);
        }
    }

    static final class Sink implements ModelGateway.UsageSink {
        final ArrayList<UsageLedger.Usage> usages = new ArrayList<>();
        int successes, failures;
        long lastAt;

        @Override public UsageLedger.Record success(ModelCatalog.Provider provider, String model,
                                                      UsageLedger.Usage usage, long atMillis) {
            successes++;
            usages.add(usage);
            lastAt = atMillis;
            return null;
        }

        @Override public void failure(ModelCatalog.Provider provider, String model, long atMillis) {
            failures++;
            lastAt = atMillis;
        }
    }

    static String chatResponse(String content, long input, long output, long cached, String finish) {
        return "{\"id\":\"synthetic\",\"object\":\"chat.completion\",\"choices\":[{\"index\":0,\"message\":"
                + "{\"role\":\"assistant\",\"content\":" + AssistantJson.quote(content) + "},\"finish_reason\":"
                + AssistantJson.quote(finish) + "}],\"usage\":{\"prompt_tokens\":" + input
                + ",\"completion_tokens\":" + output + ",\"prompt_cache_hit_tokens\":" + cached
                + ",\"total_tokens\":" + (input + output) + "}}";
    }

    static String responsesResponse(String text, long input, long output, long cached, String status) {
        return "{\"id\":\"resp_synthetic\",\"status\":" + AssistantJson.quote(status)
                + ",\"output\":[{\"type\":\"reasoning\",\"summary\":[]},{\"type\":\"message\",\"role\":\"assistant\","
                + "\"content\":[{\"type\":\"output_text\",\"text\":" + AssistantJson.quote(text)
                + "}]}],\"usage\":{\"input_tokens\":" + input + ",\"output_tokens\":" + output
                + ",\"input_tokens_details\":{\"cached_tokens\":" + cached + "},\"total_tokens\":" + (input + output) + "}}";
    }

    static void gateway() {
        ModelCatalog.Provider deepseek = ModelCatalog.provider(ModelCatalog.DEEPSEEK);
        ModelCatalog.Provider openai = ModelCatalog.provider(ModelCatalog.OPENAI);
        long at = Instant.parse("2026-12-31T16:30:00Z").toEpochMilli();
        AtomicLong clock = new AtomicLong(at);
        FakeTransport transport = new FakeTransport();
        ModelGateway gateway = new ModelGateway(transport);
        Sink sink = new Sink();
        transport.response = chatResponse(" 今日摘要：无异常。 ", 120, 30, 20, "stop");
        ModelGateway.Completion result = gateway.complete(deepseek, "https://api.deepseek.com/", "deepseek-flash",
                "sk-synthetic-in-memory", "system rules", "user payload 中文", sink, clock::get);
        ok(result.ok, "chat completion ok");
        eq("今日摘要：无异常。", result.text, "content trimmed");
        eq(120L, result.usage.inputTokens, "input tokens from response");
        eq(30L, result.usage.outputTokens, "output tokens from response");
        eq(20L, result.usage.cachedTokens, "cached tokens from response");
        eq(1, sink.successes, "success recorded once");
        eq(0, sink.failures, "no failure recorded");
        eq(at, sink.lastAt, "clock used for month attribution");
        eq("POST", transport.method, "POST used");
        eq("https://api.deepseek.com/chat/completions", transport.url, "chat endpoint");
        eq(ModelGateway.endpointUrl(deepseek, "https://api.deepseek.com/"), transport.url,
                "preview target URL helper equals the URL actually posted");
        eq("sk-synthetic-in-memory", transport.bearer, "bearer supplied to transport");
        Map<String, Object> request = AssistantJson.map(AssistantJson.parse(transport.body));
        eq("deepseek-flash", request.get("model"), "model in body");
        eq(Boolean.FALSE, request.get("stream"), "non-streaming");
        ok(request.containsKey("thinking"), "deepseek non-thinking switch present");
        ok(!request.containsKey("tools"), "no tools offered");
        List<Object> messages = AssistantJson.list(request.get("messages"));
        eq("system", AssistantJson.map(messages.get(0)).get("role"), "system message");
        eq("system rules", AssistantJson.map(messages.get(0)).get("content"), "system content");
        eq("user payload 中文", AssistantJson.map(messages.get(1)).get("content"), "exact user content");
        eq("user", AssistantJson.map(messages.get(1)).get("role"), "user message");

        transport.response = chatResponse("被截断的摘要", 10, 700, 0, "length");
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(result.ok && result.truncated, "length finish marked truncated");
        eq(2, sink.successes, "second success tracked");

        transport.response = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"无用量文本\"}}]}";
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(result.ok, "response without usage still has text");
        eq(null, result.usage, "usage unknown when absent");
        eq(null, sink.usages.get(2), "missing usage recorded distinctly");

        transport.response = "{\"error\":\"SECRET_RESPONSE_TEXT\"}";
        transport.status = 401;
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(!result.ok && result.error.contains("401") && result.error.contains("认证"), "401 mapped");
        ok(!result.error.contains("SECRET_RESPONSE_TEXT"), "server body not shown");
        eq(1, sink.failures, "401 failure recorded");
        eq(transport.calls, 4, "one transport call per attempt");

        transport.failure = new IOException("SECRET_BODY_IN_EXCEPTION");
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(!result.ok && !result.error.contains("SECRET_BODY_IN_EXCEPTION"), "exception text not leaked");
        eq(2, sink.failures, "network failure recorded");
        eq(5, transport.calls, "attempts observed");
        transport.failure = null;
        transport.status = 200;

        int before = transport.calls;
        result = gateway.complete(deepseek, "http://api.deepseek.com", "deepseek-flash", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(!result.ok, "HTTP rejected before network");
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-chat", "sk-synthetic",
                "s", "u", sink, clock::get);
        ok(!result.ok, "unverified model rejected before network");
        result = gateway.complete(deepseek, "https://api.deepseek.com", "deepseek-flash", null,
                "s", "u", sink, clock::get);
        ok(!result.ok, "missing key rejected before network");
        eq(before, transport.calls, "preflight failures never reach transport");
        eq(2, sink.failures, "preflight failures are not API failures");

        transport.response = responsesResponse("要点一。要点二。", 300, 45, 25, "completed");
        result = gateway.complete(openai, "https://api.openai.com/v1", "gpt-6-luna", "sk-synthetic-openai",
                "openai system", "openai user", sink, clock::get);
        ok(result.ok, "responses completion ok");
        eq("要点一。要点二。", result.text, "responses text from message item");
        eq(300L, result.usage.inputTokens, "responses input tokens");
        eq(45L, result.usage.outputTokens, "responses output tokens");
        eq(25L, result.usage.cachedTokens, "responses cached tokens");
        eq("https://api.openai.com/v1/responses", transport.url, "responses endpoint");
        Map<String, Object> req = AssistantJson.map(AssistantJson.parse(transport.body));
        eq("openai user", req.get("input"), "responses string input");
        eq("openai system", req.get("instructions"), "responses instructions");
        eq(Boolean.FALSE, req.get("store"), "does not store response server-side");
        ok(!req.containsKey("tools"), "no tools in responses request");
        transport.response = responsesResponse("部分", 10, 20, 0, "incomplete");
        result = gateway.complete(openai, "https://api.openai.com/v1", "gpt-6-luna", "sk-synthetic-openai",
                "s", "u", sink, clock::get);
        ok(result.ok && result.truncated, "incomplete response flagged");

        transport.response = "{\"object\":\"list\",\"data\":[{\"id\":\"deepseek-flash\"},{\"id\":\"deepseek-v4-pro\"}]}";
        ModelGateway.TestResult test = gateway.testConnection(deepseek, "https://api.deepseek.com/",
                "deepseek-flash", "sk-synthetic");
        ok(test.ok, "model list connection passes");
        eq("GET", transport.method, "models uses GET");
        eq("https://api.deepseek.com/models", transport.url, "models endpoint");
        eq(null, transport.body, "connection test has no request body");
        eq("sk-synthetic", transport.bearer, "connection test authenticates");
        transport.response = "{\"object\":\"list\",\"data\":[{\"id\":\"deepseek-flash\"}]}";
        test = gateway.testConnection(deepseek, "https://api.deepseek.com", "deepseek-v4-pro", "sk-synthetic");
        ok(!test.ok && test.message.contains("不在"), "model absent from account list fails");
        transport.status = 401;
        test = gateway.testConnection(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic");
        ok(!test.ok && test.message.contains("认证"), "connection auth error mapped");
        transport.status = 200;
        transport.failure = new IOException("SECRET");
        test = gateway.testConnection(deepseek, "https://api.deepseek.com", "deepseek-flash", "sk-synthetic");
        ok(!test.ok && !test.message.contains("SECRET"), "connection failure mapped without body");
        transport.failure = null;
        test = gateway.testConnection(deepseek, "http://api.deepseek.com", "deepseek-flash", "sk-synthetic");
        ok(!test.ok, "connection test rejects HTTP");
        test = gateway.testConnection(deepseek, "https://api.deepseek.com", "deepseek-flash", "");
        ok(!test.ok, "connection test requires key");

        FakeTransport malformedTransport = new FakeTransport();
        malformedTransport.response = "{\"choices\":[";
        Sink malformedSink = new Sink();
        ModelGateway.Completion malformed = new ModelGateway(malformedTransport).complete(deepseek,
                "https://api.deepseek.com", "deepseek-flash", "sk-synthetic", "s", "u",
                malformedSink, clock::get);
        ok(!malformed.ok, "malformed 2xx is a failure");
        eq(1, malformedSink.failures, "malformed response recorded as failed attempt");
        eq(0, malformedSink.successes, "malformed response not recorded as success");
        ok(!malformed.error.contains("choices"), "malformed body never copied into message");
    }

    static void reportExtensions() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long now = Instant.parse("2026-12-30T08:00:00Z").toEpochMilli();
        Report month = Report.month(now, zone);
        long expectedStart = Instant.parse("2026-11-30T16:00:00Z").toEpochMilli();
        eq(expectedStart, month.start, "month starts local day one midnight");
        eq(now, month.end, "month ends at now");
        Report old = Report.all(now, zone);
        eq(0L, old.start, "all-time starts zero");
        Report today = new Report(now, zone);
        ok(month.start < today.start, "month precedes today");
        eq("2026-12", UsageLedger.monthKey(now, zone), "current month key");
    }
}
