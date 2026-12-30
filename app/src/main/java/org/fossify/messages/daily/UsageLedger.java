package org.fossify.messages.daily;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.YearMonth;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Per-request usage with a pricing snapshot locked at response time. Current settings can never
 * reprice older requests. Token fields are always the provider's returned usage. Costs are a
 * low/high CNY estimate only; actual billing is always the provider's bill.
 */
final class UsageLedger {
    static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000L);
    static final BigDecimal NANO_SCALE = BigDecimal.valueOf(1_000_000_000L);
    private static final BigDecimal MAX_RATE = BigDecimal.valueOf(1_000_000L);
    private static final BigDecimal MAX_BUDGET = BigDecimal.valueOf(1_000_000_000L);

    static final class Usage {
        final long inputTokens;
        final long outputTokens;
        final long cachedTokens;

        Usage(long inputTokens, long outputTokens, long cachedTokens) {
            if (inputTokens < 0 || outputTokens < 0 || cachedTokens < 0) throw new IllegalArgumentException();
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.cachedTokens = Math.min(cachedTokens, inputTokens);
        }
    }

    /** Legacy whole-month aggregate written by v0.4 build 1. Never repriced. */
    static final class Bucket {
        long inputTokens;
        long outputTokens;
        long cachedTokens;
        long successes;
        long failures;
        long missingUsage;

        long requests() {
            return successes + failures;
        }

        void success(Usage usage) {
            successes++;
            if (usage == null) {
                missingUsage++;
                return;
            }
            inputTokens += usage.inputTokens;
            outputTokens += usage.outputTokens;
            cachedTokens += usage.cachedTokens;
        }

        void failure() {
            failures++;
        }
    }

    static final class CostRange {
        final boolean priced;
        final long lowNanos;
        final long highNanos;

        CostRange(boolean priced, long lowNanos, long highNanos) {
            this.priced = priced;
            this.lowNanos = Math.max(0, lowNanos);
            this.highNanos = Math.max(this.lowNanos, highNanos);
        }

        static CostRange unknown() {
            return new CostRange(false, 0, 0);
        }
    }

    static final class Record {
        final long atMillis;
        final String providerId;
        final String modelId;
        final long inputTokens;
        final long outputTokens;
        final long cachedTokens;
        final boolean missingUsage;
        final boolean priced;
        final long costLowNanos;
        final long costHighNanos;
        final String pricingId;

        Record(long atMillis, String providerId, String modelId, long inputTokens, long outputTokens,
               long cachedTokens, boolean missingUsage, boolean priced, long costLowNanos,
               long costHighNanos, String pricingId) {
            if (atMillis <= 0 || inputTokens < 0 || outputTokens < 0 || cachedTokens < 0 || costLowNanos < 0
                    || costHighNanos < costLowNanos) throw new IllegalArgumentException();
            this.atMillis = atMillis;
            this.providerId = providerId == null ? "" : providerId;
            this.modelId = modelId == null ? "" : modelId;
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.cachedTokens = Math.min(cachedTokens, inputTokens);
            this.missingUsage = missingUsage;
            this.priced = priced && !missingUsage;
            this.costLowNanos = this.priced ? costLowNanos : 0;
            this.costHighNanos = this.priced ? costHighNanos : 0;
            this.pricingId = priced && !missingUsage && pricingId != null ? pricingId : "";
        }

        long uncachedInputTokens() {
            return Math.max(0, inputTokens - cachedTokens);
        }

        String encode() {
            return "v2|" + atMillis + "|" + providerId + "|" + modelId + "|" + inputTokens + "|"
                    + outputTokens + "|" + cachedTokens + "|" + (missingUsage ? 1 : 0) + "|"
                    + (priced ? 1 : 0) + "|" + costLowNanos + "|" + costHighNanos + "|" + pricingId;
        }

        static Record decode(String line) {
            if (line == null) return null;
            String[] p = line.split("\\|", -1);
            if (p.length != 12 || !"v2".equals(p[0])) return null;
            try {
                long at = Long.parseLong(p[1]);
                long input = Long.parseLong(p[4]);
                long output = Long.parseLong(p[5]);
                long cached = Long.parseLong(p[6]);
                boolean missing = "1".equals(p[7]);
                boolean priced = "1".equals(p[8]);
                long low = Long.parseLong(p[9]);
                long high = Long.parseLong(p[10]);
                if (p[2].isEmpty() || p[3].isEmpty()) return null;
                return new Record(at, p[2], p[3], input, output, cached, missing, priced, low, high, p[11]);
            } catch (RuntimeException bad) {
                return null;
            }
        }
    }

    static final class Summary {
        long inputTokens;
        long outputTokens;
        long cachedTokens;
        long successes;
        long failures;
        long missingUsage;
        long pricedSuccesses;
        long unpricedSuccesses;
        long costLowNanos;
        long costHighNanos;
        boolean legacyPresent;

        long requests() {
            return successes + failures;
        }

        boolean hasUnpriced() {
            return unpricedSuccesses > 0 || legacyPresent;
        }

        long uncachedInputTokens() {
            return Math.max(0, inputTokens - cachedTokens);
        }
    }

    enum BudgetState {
        UNSET, OK, ZERO, UNPRICED, REACHED
    }

    private UsageLedger() {}

    static String monthKey(long atMillis, ZoneId zone) {
        return YearMonth.from(Instant.ofEpochMilli(atMillis).atZone(zone)).toString();
    }

    /** Empty means "not configured"; zero is a real configured value. */
    static BigDecimal optionalAmount(String raw, boolean budget) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty()) return null;
        if (!value.matches("[0-9]{1,12}(?:\\.[0-9]{1,8})?")) throw new IllegalArgumentException("请输入非负数字");
        BigDecimal number;
        try {
            number = new BigDecimal(value);
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("请输入非负数字");
        }
        if (number.compareTo(budget ? MAX_BUDGET : MAX_RATE) > 0) throw new IllegalArgumentException("数值过大");
        return number.stripTrailingZeros();
    }

    static String storeAmount(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    static Summary summarize(List<Record> records, long failures, Bucket legacy) {
        Summary s = new Summary();
        if (records != null) {
            for (Record r : records) {
                s.successes++;
                s.inputTokens += r.inputTokens;
                s.outputTokens += r.outputTokens;
                s.cachedTokens += r.cachedTokens;
                if (r.missingUsage) {
                    s.missingUsage++;
                    s.unpricedSuccesses++;
                } else if (r.priced) {
                    s.pricedSuccesses++;
                    s.costLowNanos += r.costLowNanos;
                    s.costHighNanos += r.costHighNanos;
                } else {
                    s.unpricedSuccesses++;
                }
            }
        }
        s.failures += Math.max(0, failures);
        if (legacy != null && legacy.requests() > 0) {
            s.legacyPresent = true;
            s.successes += legacy.successes;
            s.failures += legacy.failures;
            s.inputTokens += legacy.inputTokens;
            s.outputTokens += legacy.outputTokens;
            s.cachedTokens += legacy.cachedTokens;
            s.missingUsage += legacy.missingUsage;
            // Old monthly aggregates have no per-request price snapshot. They remain an unknown
            // part of the estimate and are never re-priced with today's rates.
            s.unpricedSuccesses += legacy.successes;
        }
        return s;
    }

    static BudgetState budgetState(Summary summary, String budgetRaw) {
        BigDecimal budget;
        try {
            budget = optionalAmount(budgetRaw, true);
        } catch (IllegalArgumentException bad) {
            return BudgetState.UNPRICED;
        }
        if (budget == null) return BudgetState.UNSET;
        if (budget.signum() == 0) return BudgetState.ZERO;
        if (summary == null || summary.hasUnpriced()) return BudgetState.UNPRICED;
        BigDecimal high = BigDecimal.valueOf(summary.costHighNanos, 9);
        return high.compareTo(budget) >= 0 ? BudgetState.REACHED : BudgetState.OK;
    }

    static boolean allowed(BudgetState state) {
        return state == BudgetState.UNSET || state == BudgetState.OK;
    }

    static String costDisplay(Summary summary, boolean activeQuoteAvailable) {
        if (summary == null || summary.requests() == 0)
            return activeQuoteAvailable ? "¥0.00" : "未知";
        if (summary.pricedSuccesses > 0) {
            String range = formatRange(summary.costLowNanos, summary.costHighNanos);
            return summary.hasUnpriced() ? range + " + 未知" : range;
        }
        return "未知";
    }

    static String formatNanos(long nanos) {
        return formatMoney(BigDecimal.valueOf(nanos, 9));
    }

    static String formatRange(long lowNanos, long highNanos) {
        if (lowNanos == highNanos) return formatNanos(lowNanos);
        return formatNanos(lowNanos) + "–" + formatNanos(highNanos);
    }

    /** Sub-cent estimates keep enough precision to show official Flash ranges honestly. */
    static String formatMoney(BigDecimal amount) {
        if (amount == null) return "未知";
        BigDecimal abs = amount.abs();
        int scale = abs.compareTo(new BigDecimal("0.01")) < 0 ? 8
                : abs.compareTo(BigDecimal.ONE) < 0 ? 4 : 2;
        String plain = amount.setScale(scale, RoundingMode.HALF_UP).toPlainString();
        if (!plain.contains(".")) return "¥" + plain + ".00";
        int dot = plain.indexOf('.');
        while (plain.endsWith("0") && plain.length() - plain.indexOf('.') - 1 > 2)
            plain = plain.substring(0, plain.length() - 1);
        return "¥" + plain;
    }

    static String tokens(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    /** Legacy aggregate serialization kept only to read old installs; never used for new records. */
    static String encode(Bucket bucket) {
        return "v1;input=" + bucket.inputTokens
                + ";output=" + bucket.outputTokens
                + ";cached=" + bucket.cachedTokens
                + ";successes=" + bucket.successes
                + ";failures=" + bucket.failures
                + ";missing=" + bucket.missingUsage;
    }

    static Bucket decode(String encoded) {
        Bucket result = new Bucket();
        if (encoded == null || encoded.isEmpty()) return result;
        try {
            for (String part : encoded.split(";")) {
                int at = part.indexOf('=');
                if (at <= 0) continue;
                String key = part.substring(0, at);
                long value = Long.parseLong(part.substring(at + 1));
                if (value < 0) return new Bucket();
                switch (key) {
                    case "input": result.inputTokens = value; break;
                    case "output": result.outputTokens = value; break;
                    case "cached": result.cachedTokens = value; break;
                    case "successes": result.successes = value; break;
                    case "failures": result.failures = value; break;
                    case "missing": result.missingUsage = value; break;
                    default: break;
                }
            }
        } catch (RuntimeException bad) {
            return new Bucket();
        }
        if (result.cachedTokens > result.inputTokens) result.cachedTokens = result.inputTokens;
        return result;
    }

    /*
     * Deprecated whole-month helpers from the first v0.4 build. They intentionally do not
     * recalculate: old aggregates had no per-request snapshot, so their cost is unknown.
     */
    @Deprecated static BigDecimal estimate(Bucket bucket, String inputRate, String outputRate) {
        return null;
    }

    @Deprecated static BudgetState budgetState(Bucket bucket, String budget, String inputRate, String outputRate) {
        return BudgetState.UNPRICED;
    }
}
