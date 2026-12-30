package org.fossify.messages.daily;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local conversation history. Local SMS result rows (parcel codes, ledger entries, cleanup ids) are
 * never stored; those history items only remember the query kind and re-run against the live inbox.
 */
final class ConversationHistory {
    static final class Entry {
        final String kind;
        final String question;
        final String answer;
        final String meta;
        final long at;

        Entry(String kind, String question, String answer, String meta, long at) {
            this.kind = kind == null ? "" : kind;
            this.question = question == null ? "" : question;
            this.answer = answer == null ? "" : answer;
            this.meta = meta == null ? "" : meta;
            this.at = at;
        }
    }

    private static final int LIMIT = 20;
    private final SharedPreferences prefs;

    ConversationHistory(Context context) {
        prefs = context.getSharedPreferences("assistant_history", Context.MODE_PRIVATE);
        // Scrub legacy local-query rows at startup: older builds stored the raw routing question.
        list();
    }

    synchronized List<Entry> list() {
        ArrayList<Entry> result = new ArrayList<>();
        boolean changed = false;
        try {
            List<Object> rows = AssistantJson.list(AssistantJson.parse(prefs.getString("entries", "[]")));
            if (rows == null) return result;
            for (Object row : rows) {
                Map<String, Object> map = AssistantJson.map(row);
                if (map == null) continue;
                String kind = str(map.get("kind"));
                String question = str(map.get("question"));
                String answer = str(map.get("answer"));
                String meta = str(map.get("meta"));
                if (localQuery(kind)) {
                    if (!question.isEmpty() || !answer.isEmpty() || !meta.isEmpty()) changed = true;
                    question = "";
                    answer = "";
                    meta = "";
                }
                Long at = AssistantJson.nonNegativeLong(map.get("at"));
                result.add(new Entry(kind, question, answer, meta, at == null ? 0 : at));
            }
        } catch (RuntimeException ignored) {
            return result;
        }
        if (changed) write(result);
        return result;
    }

    synchronized void record(String kind, String question, String answer, String meta) {
        if (localQuery(kind)) {
            question = "";
            answer = "";
            meta = "";
        }
        List<Entry> entries = list();
        entries.add(0, new Entry(kind, question, answer, meta, System.currentTimeMillis()));
        while (entries.size() > LIMIT) entries.remove(entries.size() - 1);
        write(entries);
    }

    synchronized void attachLatest(String kind, String question, String answer, String meta) {
        if (localQuery(kind)) {
            question = "";
            answer = "";
            meta = "";
        }
        List<Entry> entries = list();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (kind.equals(entry.kind) && question.equals(entry.question)) {
                entries.set(i, new Entry(entry.kind, entry.question, answer, meta, entry.at));
                write(entries);
                return;
            }
        }
        record(kind, question, answer, meta);
    }

    synchronized void clear() {
        prefs.edit().remove("entries").apply();
    }

    private void write(List<Entry> entries) {
        ArrayList<Map<String, Object>> rows = new ArrayList<>();
        for (Entry entry : entries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", entry.kind);
            // Local-query rows persist only kind + time (no question, answer or meta).
            if (!localQuery(entry.kind)) {
                row.put("question", entry.question);
                if (!entry.answer.isEmpty()) row.put("answer", entry.answer);
                if (!entry.meta.isEmpty()) row.put("meta", entry.meta);
            }
            row.put("at", entry.at);
            rows.add(row);
        }
        prefs.edit().putString("entries", AssistantJson.stringify(rows)).apply();
    }

    private static boolean localQuery(String kind) {
        if (kind == null) return false;
        try {
            return AssistantIntents.localQuery(AssistantIntents.Kind.valueOf(kind));
        } catch (IllegalArgumentException bad) {
            return false;
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
