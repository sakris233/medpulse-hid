package com.bletyper.app.store;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small strict JSON reader/writer used by local persistence. It deliberately has no Android or
 * third-party dependencies so backup and template logic can run in plain Java tests.
 */
final class StoreJson {
    private static final int MAX_DEPTH = 128;

    private StoreJson() {
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder(256);
        writeValue(out, value, 0);
        return out.toString();
    }

    static Object parse(String json) {
        if (json == null) {
            throw new JsonParseException("JSON input is null", 0);
        }
        return new Parser(json).parse();
    }

    static Map<String, Object> asObject(Object value, String location) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException(location + " must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) value;
        return map;
    }

    static List<Object> asArray(Object value, String location) {
        if (!(value instanceof List)) {
            throw new IllegalArgumentException(location + " must be a JSON array");
        }
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) value;
        return list;
    }

    static String requiredString(Map<String, Object> object, String key, String location) {
        if (!object.containsKey(key) || object.get(key) == null) {
            throw new IllegalArgumentException(location + "." + key + " is required");
        }
        Object value = object.get(key);
        if (!(value instanceof String)) {
            throw new IllegalArgumentException(location + "." + key + " must be a string");
        }
        return (String) value;
    }

    static String optionalString(Map<String, Object> object, String key, String fallback) {
        Object value = object.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        return (String) value;
    }

    static boolean optionalBoolean(Map<String, Object> object, String key, boolean fallback) {
        Object value = object.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Boolean)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return (Boolean) value;
    }

    static int requiredInt(Map<String, Object> object, String key, String location) {
        long value = requiredLong(object, key, location);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(location + "." + key + " is outside the int range");
        }
        return (int) value;
    }

    static long requiredLong(Map<String, Object> object, String key, String location) {
        if (!object.containsKey(key) || object.get(key) == null) {
            throw new IllegalArgumentException(location + "." + key + " is required");
        }
        Object value = object.get(key);
        if (value instanceof Long) {
            return (Long) value;
        }
        if (value instanceof Integer) {
            return ((Integer) value).longValue();
        }
        if (value instanceof Double) {
            double number = (Double) value;
            long asLong = (long) number;
            if (!Double.isFinite(number) || number != (double) asLong) {
                throw new IllegalArgumentException(location + "." + key + " must be a whole number");
            }
            return asLong;
        }
        throw new IllegalArgumentException(location + "." + key + " must be a number");
    }

    static long optionalLong(Map<String, Object> object, String key, long fallback) {
        return object.get(key) == null ? fallback : requiredLong(object, key, "value");
    }

    static void requireKeys(Map<String, Object> object, String location, String... allowedKeys) {
        java.util.Set<String> allowed = new java.util.HashSet<>();
        for (String key : allowedKeys) {
            allowed.add(key);
        }
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException(location + " contains unsupported field '" + key + "'");
            }
        }
    }

    private static void writeValue(StringBuilder out, Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("JSON nesting exceeds " + MAX_DEPTH);
        }
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            writeString(out, (String) value);
        } else if (value instanceof Boolean) {
            out.append(value.toString());
        } else if (value instanceof Integer || value instanceof Long
                || value instanceof Short || value instanceof Byte) {
            out.append(((Number) value).longValue());
        } else if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (!Double.isFinite(number)) {
                throw new IllegalArgumentException("JSON does not support NaN or Infinity");
            }
            out.append(number);
        } else if (value instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException("JSON object keys must be strings");
                }
                if (!first) out.append(',');
                first = false;
                writeString(out, (String) entry.getKey());
                out.append(':');
                writeValue(out, entry.getValue(), depth + 1);
            }
            out.append('}');
        } else if (value instanceof List) {
            out.append('[');
            boolean first = true;
            for (Object item : (List<?>) value) {
                if (!first) out.append(',');
                first = false;
                writeValue(out, item, depth + 1);
            }
            out.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported JSON value type: " + value.getClass().getName());
        }
    }

    private static void writeString(StringBuilder out, String value) {
        out.append('"');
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
                    if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                        out.append("\\u");
                        String hex = Integer.toHexString(c);
                        for (int pad = hex.length(); pad < 4; pad++) out.append('0');
                        out.append(hex);
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }

    static final class JsonParseException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        JsonParseException(String message, int position) {
            super(message + " at character " + position);
        }
    }

    private static final class Parser {
        private final String source;
        private int pos;

        Parser(String source) {
            this.source = source;
            if (!source.isEmpty() && source.charAt(0) == '\uFEFF') {
                pos = 1;
            }
        }

        Object parse() {
            skipWhitespace();
            if (pos >= source.length()) {
                throw error("JSON input is empty");
            }
            Object value = parseValue(0);
            skipWhitespace();
            if (pos != source.length()) {
                throw error("Unexpected trailing content");
            }
            return value;
        }

        private Object parseValue(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("JSON nesting exceeds " + MAX_DEPTH);
            }
            skipWhitespace();
            if (pos >= source.length()) {
                throw error("Unexpected end of JSON");
            }
            char c = source.charAt(pos);
            switch (c) {
                case '{': return parseObject(depth + 1);
                case '[': return parseArray(depth + 1);
                case '"': return parseString();
                case 't': expectLiteral("true"); return Boolean.TRUE;
                case 'f': expectLiteral("false"); return Boolean.FALSE;
                case 'n': expectLiteral("null"); return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw error("Unexpected character '" + printable(c) + "'");
            }
        }

        private Map<String, Object> parseObject(int depth) {
            pos++;
            LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            skipWhitespace();
            if (consume('}')) return out;
            while (true) {
                skipWhitespace();
                if (pos >= source.length() || source.charAt(pos) != '"') {
                    throw error("Object keys must be quoted strings");
                }
                String key = parseString();
                if (out.containsKey(key)) {
                    throw error("Duplicate object key '" + key + "'");
                }
                skipWhitespace();
                if (!consume(':')) {
                    throw error("Expected ':' after object key");
                }
                Object value = parseValue(depth);
                out.put(key, value);
                skipWhitespace();
                if (consume('}')) return out;
                if (!consume(',')) {
                    throw error("Expected ',' or '}' in object");
                }
            }
        }

        private List<Object> parseArray(int depth) {
            pos++;
            ArrayList<Object> out = new ArrayList<>();
            skipWhitespace();
            if (consume(']')) return out;
            while (true) {
                out.add(parseValue(depth));
                skipWhitespace();
                if (consume(']')) return out;
                if (!consume(',')) {
                    throw error("Expected ',' or ']' in array");
                }
            }
        }

        private String parseString() {
            pos++;
            StringBuilder out = new StringBuilder();
            while (pos < source.length()) {
                char c = source.charAt(pos++);
                if (c == '"') return out.toString();
                if (c == '\\') {
                    if (pos >= source.length()) throw error("Unfinished escape sequence");
                    char escaped = source.charAt(pos++);
                    switch (escaped) {
                        case '"': out.append('"'); break;
                        case '\\': out.append('\\'); break;
                        case '/': out.append('/'); break;
                        case 'b': out.append('\b'); break;
                        case 'f': out.append('\f'); break;
                        case 'n': out.append('\n'); break;
                        case 'r': out.append('\r'); break;
                        case 't': out.append('\t'); break;
                        case 'u': out.append(parseUnicodeEscape()); break;
                        default: throw error("Invalid escape sequence \\" + printable(escaped));
                    }
                } else {
                    if (c < 0x20) {
                        throw error("Unescaped control character in string");
                    }
                    out.append(c);
                }
            }
            throw error("Unterminated string");
        }

        private char parseUnicodeEscape() {
            if (pos + 4 > source.length()) throw error("Incomplete Unicode escape");
            int value = 0;
            for (int i = 0; i < 4; i++) {
                char c = source.charAt(pos++);
                int digit;
                if (c >= '0' && c <= '9') digit = c - '0';
                else if (c >= 'a' && c <= 'f') digit = c - 'a' + 10;
                else if (c >= 'A' && c <= 'F') digit = c - 'A' + 10;
                else throw error("Invalid Unicode escape digit '" + printable(c) + "'");
                value = (value << 4) | digit;
            }
            return (char) value;
        }

        private Object parseNumber() {
            int start = pos;
            consume('-');
            if (pos >= source.length()) throw error("Incomplete number");
            if (source.charAt(pos) == '0') {
                pos++;
                if (pos < source.length() && isDigit(source.charAt(pos))) {
                    throw error("Leading zero in number");
                }
            } else if (source.charAt(pos) >= '1' && source.charAt(pos) <= '9') {
                pos++;
                while (pos < source.length() && isDigit(source.charAt(pos))) pos++;
            } else {
                throw error("Invalid number");
            }
            boolean fractional = false;
            if (pos < source.length() && source.charAt(pos) == '.') {
                fractional = true;
                pos++;
                if (pos >= source.length() || !isDigit(source.charAt(pos))) {
                    throw error("Fraction has no digits");
                }
                while (pos < source.length() && isDigit(source.charAt(pos))) pos++;
            }
            if (pos < source.length() && (source.charAt(pos) == 'e' || source.charAt(pos) == 'E')) {
                fractional = true;
                pos++;
                if (pos < source.length() && (source.charAt(pos) == '+' || source.charAt(pos) == '-')) pos++;
                if (pos >= source.length() || !isDigit(source.charAt(pos))) {
                    throw new JsonParseException("Exponent has no digits", pos);
                }
                while (pos < source.length() && isDigit(source.charAt(pos))) pos++;
            }
            String token = source.substring(start, pos);
            try {
                if (!fractional) {
                    try {
                        return Long.valueOf(Long.parseLong(token));
                    } catch (NumberFormatException ignored) {
                        // Very large integers remain representable as finite doubles.
                    }
                }
                double value = Double.parseDouble(token);
                if (!Double.isFinite(value)) throw error("Number is outside the finite range");
                return value;
            } catch (NumberFormatException e) {
                throw error("Invalid number '" + token + "'");
            }
        }

        private void expectLiteral(String literal) {
            if (!source.startsWith(literal, pos)) {
                throw error("Expected '" + literal + "'");
            }
            pos += literal.length();
        }

        private boolean consume(char expected) {
            if (pos < source.length() && source.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        private void skipWhitespace() {
            while (pos < source.length()) {
                char c = source.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }

        private JsonParseException error(String message) {
            return new JsonParseException(message, pos);
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static String printable(char c) {
            if (c < 0x20 || c > 0x7e) {
                return String.format("\\u%04x", (int) c);
            }
            return String.valueOf(c);
        }
    }
}
