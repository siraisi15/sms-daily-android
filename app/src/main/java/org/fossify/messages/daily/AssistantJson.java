package org.fossify.messages.daily;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small dependency-free JSON reader/writer for the two API envelopes we consume.
 * Error messages never contain response text, so untrusted server content is not logged by accident.
 */
final class AssistantJson {
    private static final int MAX_DEPTH = 48;
    private final String text;
    private int index;

    private AssistantJson(String text) {
        this.text = text;
    }

    static Object parse(String value) {
        if (value == null) throw invalid();
        AssistantJson parser = new AssistantJson(value);
        Object result = parser.read(0);
        parser.space();
        if (parser.index != value.length()) throw invalid();
        return result;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid JSON");
    }

    private void space() {
        while (index < text.length()) {
            char c = text.charAt(index);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') index++;
            else break;
        }
    }

    private Object read(int depth) {
        if (depth > MAX_DEPTH) throw invalid();
        space();
        if (index >= text.length()) throw invalid();
        char c = text.charAt(index);
        if (c == '{') {
            index++;
            LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            space();
            if (peek('}')) {
                index++;
                return map;
            }
            while (true) {
                space();
                if (!peek('"')) throw invalid();
                String name = string();
                space();
                expect(':');
                map.put(name, read(depth + 1));
                space();
                if (peek(',')) {
                    index++;
                    continue;
                }
                expect('}');
                return map;
            }
        }
        if (c == '[') {
            index++;
            ArrayList<Object> list = new ArrayList<>();
            space();
            if (peek(']')) {
                index++;
                return list;
            }
            while (true) {
                list.add(read(depth + 1));
                space();
                if (peek(',')) {
                    index++;
                    continue;
                }
                expect(']');
                return list;
            }
        }
        if (c == '"') return string();
        if (c == '-' || (c >= '0' && c <= '9')) return number();
        if (text.startsWith("true", index)) {
            index += 4;
            return Boolean.TRUE;
        }
        if (text.startsWith("false", index)) {
            index += 5;
            return Boolean.FALSE;
        }
        if (text.startsWith("null", index)) {
            index += 4;
            return null;
        }
        throw invalid();
    }

    private boolean peek(char c) {
        return index < text.length() && text.charAt(index) == c;
    }

    private void expect(char c) {
        if (!peek(c)) throw invalid();
        index++;
    }

    private String string() {
        expect('"');
        StringBuilder out = new StringBuilder();
        while (index < text.length()) {
            char c = text.charAt(index++);
            if (c == '"') return out.toString();
            if (c < 0x20) throw invalid();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (index >= text.length()) throw invalid();
            char esc = text.charAt(index++);
            switch (esc) {
                case '"': out.append('"'); break;
                case '\\': out.append('\\'); break;
                case '/': out.append('/'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'n': out.append('\n'); break;
                case 'r': out.append('\r'); break;
                case 't': out.append('\t'); break;
                case 'u':
                    if (index + 4 > text.length()) throw invalid();
                    int value = 0;
                    for (int i = 0; i < 4; i++) {
                        int digit = Character.digit(text.charAt(index++), 16);
                        if (digit < 0) throw invalid();
                        value = value * 16 + digit;
                    }
                    out.append((char) value);
                    break;
                default:
                    throw invalid();
            }
        }
        throw invalid();
    }

    private Number number() {
        int start = index;
        if (peek('-')) index++;
        while (index < text.length()) {
            char c = text.charAt(index);
            if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') index++;
            else break;
        }
        String value = text.substring(start, index);
        try {
            if (value.indexOf('.') < 0 && value.indexOf('e') < 0 && value.indexOf('E') < 0) {
                return Long.parseLong(value);
            }
            double parsed = Double.parseDouble(value);
            if (Double.isNaN(parsed) || Double.isInfinite(parsed)) throw invalid();
            return parsed;
        } catch (NumberFormatException bad) {
            throw invalid();
        }
    }

    /** Returns an integral non-negative long, or null when the field is absent or unusable. */
    static Long nonNegativeLong(Object value) {
        if (!(value instanceof Number)) return null;
        Number number = (Number) value;
        long result;
        if (number instanceof Long || number instanceof Integer) {
            result = number.longValue();
        } else {
            double d = number.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d) || d < 0 || d > Long.MAX_VALUE || d != Math.rint(d)) return null;
            result = (long) d;
        }
        return result < 0 ? null : result;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        if (!(value instanceof Map)) return null;
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object value) {
        if (!(value instanceof List)) return null;
        return (List<Object>) value;
    }

    static String string(Object value) {
        return value instanceof String ? (String) value : null;
    }

    static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        return out.append('"').toString();
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    private static void write(StringBuilder out, Object value) {
        if (value == null) out.append("null");
        else if (value instanceof String) out.append(quote((String) value));
        else if (value instanceof Boolean || value instanceof Number) out.append(value.toString());
        else if (value instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!first) out.append(',');
                first = false;
                out.append(quote(String.valueOf(entry.getKey()))).append(':');
                write(out, entry.getValue());
            }
            out.append('}');
        } else if (value instanceof Iterable) {
            out.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) value) {
                if (!first) out.append(',');
                first = false;
                write(out, item);
            }
            out.append(']');
        } else throw new IllegalArgumentException("Unsupported JSON value");
    }
}
