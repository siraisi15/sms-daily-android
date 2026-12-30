package org.fossify.messages.daily;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * CNY reference-rate snapshot for model requests. DeepSeek references were checked against
 * https://api-docs.deepseek.com/zh-cn/quick_start/pricing/ on 2026-12-30 (Flash/V4 Pro;
 * off-peak and peak bands). OpenAI models have no built-in CNY reference here.
 */
final class ModelPricing {
    static final String DEEPSEEK_SOURCE = "https://api-docs.deepseek.com/zh-cn/quick_start/pricing/";
    static final String CHECKED_ON = "2026-12-30";

    static final class Rates {
        final BigDecimal cacheHit;
        final BigDecimal cacheMiss;
        final BigDecimal output;

        Rates(BigDecimal cacheHit, BigDecimal cacheMiss, BigDecimal output) {
            if (cacheHit == null || cacheMiss == null || output == null) throw new IllegalArgumentException();
            if (cacheHit.signum() < 0 || cacheMiss.signum() < 0 || output.signum() < 0)
                throw new IllegalArgumentException();
            this.cacheHit = cacheHit;
            this.cacheMiss = cacheMiss;
            this.output = output;
        }
    }

    static final class Quote {
        final String id;
        final String label;
        final String sourceUrl;
        final String checkedOn;
        final boolean official;
        final Rates low;
        final Rates high;

        Quote(String id, String label, String sourceUrl, String checkedOn, boolean official, Rates low, Rates high) {
            this.id = id;
            this.label = label;
            this.sourceUrl = sourceUrl;
            this.checkedOn = checkedOn;
            this.official = official;
            this.low = low;
            this.high = high;
        }
    }

    private ModelPricing() {}

    static Quote official(ModelCatalog.Provider provider, String model) {
        if (provider == null || model == null || !ModelCatalog.DEEPSEEK.equals(provider.id)) return null;
        if ("deepseek-flash".equals(model)) {
            return new Quote("deepseek-official-" + CHECKED_ON, "DeepSeek 官方参考价（" + CHECKED_ON + "）",
                    DEEPSEEK_SOURCE, CHECKED_ON, true,
                    rates("0.02", "1", "4"), rates("0.04", "2", "8"));
        }
        if ("deepseek-v4-pro".equals(model)) {
            return new Quote("deepseek-official-" + CHECKED_ON, "DeepSeek 官方参考价（" + CHECKED_ON + "）",
                    DEEPSEEK_SOURCE, CHECKED_ON, true,
                    rates("0.15", "4.5", "13.5"), rates("0.30", "9", "27"));
        }
        return null;
    }

    private static Rates rates(String hit, String miss, String out) {
        return new Rates(new BigDecimal(hit), new BigDecimal(miss), new BigDecimal(out));
    }

    static Quote custom(Rates rates) {
        if (rates == null) return null;
        String id = "custom-" + plain(rates.cacheHit) + "_" + plain(rates.cacheMiss) + "_" + plain(rates.output);
        return new Quote(id, "自定义费率（仅影响此后请求）", "", "", false, rates, rates);
    }

    /** all three blank -> null (use official reference); partial/invalid -> IllegalArgumentException. */
    static Rates parseCustom(String hit, String miss, String out) {
        BigDecimal h = UsageLedger.optionalAmount(hit, false);
        BigDecimal m = UsageLedger.optionalAmount(miss, false);
        BigDecimal o = UsageLedger.optionalAmount(out, false);
        if (h == null && m == null && o == null) return null;
        if (h == null || m == null || o == null) throw new IllegalArgumentException("三项自定义费率需同时填写或全部留空");
        return new Rates(h, m, o);
    }

    static UsageLedger.CostRange estimate(UsageLedger.Usage usage, Quote quote) {
        if (usage == null || quote == null) return UsageLedger.CostRange.unknown();
        long low = nanos(usage, quote.low);
        long high = nanos(usage, quote.high);
        return new UsageLedger.CostRange(true, low, high);
    }

    private static long nanos(UsageLedger.Usage usage, Rates rates) {
        long hit = Math.min(usage.cachedTokens, usage.inputTokens);
        long miss = usage.inputTokens - hit;
        BigDecimal amount = BigDecimal.valueOf(hit).multiply(rates.cacheHit)
                .add(BigDecimal.valueOf(miss).multiply(rates.cacheMiss))
                .add(BigDecimal.valueOf(usage.outputTokens).multiply(rates.output));
        // amount is yuan * 1,000,000; multiply by 1e9 and divide by 1e6 to get CNY nanos.
        return amount.multiply(UsageLedger.NANO_SCALE)
                .divide(UsageLedger.MILLION, 0, RoundingMode.HALF_UP).longValueExact();
    }

    static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    static String describe(Quote quote) {
        if (quote == null) return "未配置参考费率，估算未知";
        if (quote.official) {
            return "缓存命中 ¥" + plain(quote.low.cacheHit) + "–" + plain(quote.high.cacheHit)
                    + "；未命中 ¥" + plain(quote.low.cacheMiss) + "–" + plain(quote.high.cacheMiss)
                    + "；输出 ¥" + plain(quote.low.output) + "–" + plain(quote.high.output)
                    + "（元 / 百万 tokens，空闲–高峰）";
        }
        return "缓存命中 ¥" + plain(quote.low.cacheHit) + "；未命中 ¥" + plain(quote.low.cacheMiss)
                + "；输出 ¥" + plain(quote.low.output) + "（元 / 百万 tokens）";
    }
}
