package org.fossify.messages.daily;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Private usage storage. New records are per-request snapshots: returned tokens, actual model,
 * completed-at time, cached/miss split, locked CNY amount interval and pricing version. The v1
 * month aggregate is read-only legacy data and is marked unknown rather than repriced.
 */
final class UsageStore implements ModelGateway.UsageSink {
    private static final String ENTRY_PREFIX = "entries.";
    private static final String FAIL_PREFIX = "failures.";
    private static final String LEGACY_PREFIX = "month.";
    private final SharedPreferences prefs;
    private final AssistantPrefs config;

    UsageStore(Context context) {
        prefs = context.getSharedPreferences("assistant_usage", Context.MODE_PRIVATE);
        config = new AssistantPrefs(context);
    }

    @Override public synchronized UsageLedger.Record success(ModelCatalog.Provider provider, String model,
                                                              UsageLedger.Usage usage, long atMillis) {
        if (provider == null || model == null) throw new IllegalArgumentException("Missing model for usage");
        String month = UsageLedger.monthKey(atMillis, ZoneId.systemDefault());
        ArrayList<UsageLedger.Record> records = readRecords(month);
        ModelPricing.Quote quote = quoteFor(provider, model);
        UsageLedger.CostRange cost = ModelPricing.estimate(usage, quote);
        boolean missing = usage == null;
        UsageLedger.Record record = new UsageLedger.Record(atMillis, provider.id, model,
                missing ? 0 : usage.inputTokens, missing ? 0 : usage.outputTokens,
                missing ? 0 : usage.cachedTokens, missing, cost.priced, cost.lowNanos, cost.highNanos,
                cost.priced && quote != null ? quote.id : "");
        records.add(record);
        writeRecords(month, records);
        return record;
    }

    @Override public synchronized void failure(ModelCatalog.Provider provider, String model, long atMillis) {
        String month = UsageLedger.monthKey(atMillis, ZoneId.systemDefault());
        long count = prefs.getLong(FAIL_PREFIX + month, 0);
        prefs.edit().putLong(FAIL_PREFIX + month, count + 1).apply();
    }

    /** Active pricing for a new request. Custom overrides replace (never reprice) official rates. */
    synchronized ModelPricing.Quote quoteFor(ModelCatalog.Provider provider, String model) {
        if (provider == null || model == null) return null;
        String[] custom = config.customRates(provider.id, model);
        boolean any = !custom[0].trim().isEmpty() || !custom[1].trim().isEmpty() || !custom[2].trim().isEmpty();
        if (!any) return ModelPricing.official(provider, model);
        try {
            ModelPricing.Rates rates = ModelPricing.parseCustom(custom[0], custom[1], custom[2]);
            return ModelPricing.custom(rates);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    synchronized UsageLedger.Summary currentSummary(long now) {
        return month(UsageLedger.monthKey(now, ZoneId.systemDefault())).summary;
    }

    synchronized Month month(String month) {
        ArrayList<UsageLedger.Record> records = readRecords(month);
        long failures = prefs.getLong(FAIL_PREFIX + month, 0);
        UsageLedger.Bucket legacy = UsageLedger.decode(prefs.getString(LEGACY_PREFIX + month, ""));
        UsageLedger.Summary summary = UsageLedger.summarize(records, failures, legacy);
        return new Month(month, records, failures, legacy, summary);
    }

    /** Newest month first; includes legacy months and months with only failed attempts. */
    synchronized List<Month> history() {
        TreeSet<String> months = new TreeSet<>(Collections.reverseOrder());
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(ENTRY_PREFIX)) months.add(key.substring(ENTRY_PREFIX.length()));
            else if (key.startsWith(FAIL_PREFIX)) months.add(key.substring(FAIL_PREFIX.length()));
            else if (key.startsWith(LEGACY_PREFIX)) months.add(key.substring(LEGACY_PREFIX.length()));
        }
        ArrayList<Month> result = new ArrayList<>();
        for (String month : months) {
            if (!month.matches("\\d{4}-\\d{2}")) continue;
            Month item = month(month);
            if (item.summary.requests() > 0) result.add(item);
        }
        return result;
    }

    private ArrayList<UsageLedger.Record> readRecords(String month) {
        ArrayList<UsageLedger.Record> result = new ArrayList<>();
        String stored = prefs.getString(ENTRY_PREFIX + month, "");
        if (stored.isEmpty()) return result;
        for (String line : stored.split("\\n")) {
            if (line.isEmpty()) continue;
            UsageLedger.Record record = UsageLedger.Record.decode(line);
            if (record != null) result.add(record);
        }
        return result;
    }

    private void writeRecords(String month, List<UsageLedger.Record> records) {
        StringBuilder out = new StringBuilder();
        for (UsageLedger.Record record : records) {
            if (out.length() > 0) out.append('\n');
            out.append(record.encode());
        }
        prefs.edit().putString(ENTRY_PREFIX + month, out.toString()).apply();
    }

    static final class Month {
        final String month;
        final List<UsageLedger.Record> records;
        final long failureCount;
        final UsageLedger.Bucket legacy;
        final UsageLedger.Summary summary;

        Month(String month, List<UsageLedger.Record> records, long failureCount,
              UsageLedger.Bucket legacy, UsageLedger.Summary summary) {
            this.month = month;
            this.records = records;
            this.failureCount = failureCount;
            this.legacy = legacy;
            this.summary = summary;
        }
    }
}
