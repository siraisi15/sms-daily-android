package org.fossify.messages.daily;

/** Deterministic local routing. Unknown questions go to the model, never to an SMS/delete action. */
final class AssistantIntents {
    enum Kind { HOME, SUMMARY, PARCELS, LEDGER, CLEANUP, ASK }

    private AssistantIntents() {}

    static Kind route(String input) {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty()) return Kind.ASK;
        if (text.contains("清理")) return Kind.CLEANUP;
        if (text.matches("(今天|今日)?(查查|查询|有没有|有几个|有多少|有哪些)?(快递|取件码)[？?]?")) return Kind.PARCELS;
        if (text.matches("(本月|这个月)(收支|花了多少钱)[？?]?")) return Kind.LEDGER;
        if (SummaryQuery.wantsSummary(text)) return Kind.SUMMARY;
        if (text.contains("快递") || text.contains("包裹") || text.contains("取件")
                || text.contains("驿站") || text.contains("丰巢") || text.contains("菜鸟")) return Kind.PARCELS;
        if (text.contains("收支") || ((text.contains("本月") || text.contains("这个月") || text.contains("当月"))
                && (text.contains("收入") || text.contains("支出") || text.contains("花") || text.contains("进账"))))
            return Kind.LEDGER;
        if (text.contains("短信") && (text.contains("总结") || text.contains("摘要")
                || text.contains("今天") || text.contains("今日"))) return Kind.SUMMARY;
        return Kind.ASK;
    }

    static boolean local(Kind kind) {
        return kind == Kind.SUMMARY || kind == Kind.PARCELS || kind == Kind.LEDGER || kind == Kind.CLEANUP;
    }

    /**
     * Local-only inbox queries. Their history stores only kind + time: any question typed for
     * routing (for example "查快递 72-8041") must never be persisted or shown as the title.
     */
    static boolean localQuery(Kind kind) {
        return kind == Kind.PARCELS || kind == Kind.LEDGER || kind == Kind.CLEANUP;
    }
}
