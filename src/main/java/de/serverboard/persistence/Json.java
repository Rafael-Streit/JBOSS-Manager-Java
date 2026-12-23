package de.serverboard.persistence;

import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small JSON codec for the application's fixed, dependency-free storage format. */
public final class Json {
    private Json() { }

    public static Object parse(String source) {
        Parser parser = new Parser(source);
        Object value = parser.value();
        parser.whitespace();
        if (!parser.finished()) throw new IllegalArgumentException("Unexpected content after JSON value");
        return value;
    }

    public static String write(Object value) {
        StringBuilder out = new StringBuilder();
        append(out, value);
        return out.toString();
    }

    private static void append(StringBuilder out, Object value) {
        if (value == null) out.append("null");
        else if (value instanceof String text) string(out, text);
        else if (value instanceof Number || value instanceof Boolean) out.append(value);
        else if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) out.append(',');
                first = false;
                string(out, String.valueOf(entry.getKey()));
                out.append(':');
                append(out, entry.getValue());
            }
            out.append('}');
        } else if (value instanceof Iterable<?> values) {
            out.append('[');
            boolean first = true;
            for (Object item : values) {
                if (!first) out.append(',');
                first = false;
                append(out, item);
            }
            out.append(']');
        } else throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass());
    }

    private static void string(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static final class Parser {
        private final String source;
        private int index;

        private Parser(String source) { this.source = source; }
        private boolean finished() { return index >= source.length(); }
        private void whitespace() {
            while (!finished() && Character.isWhitespace(source.charAt(index))) index++;
        }

        private Object value() {
            whitespace();
            if (finished()) throw error("Expected a JSON value");
            return switch (source.charAt(index)) {
                case '{' -> object();
                case '[' -> array();
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        private Map<String, Object> object() {
            index++;
            Map<String, Object> result = new LinkedHashMap<>();
            whitespace();
            if (take('}')) return result;
            while (true) {
                whitespace();
                if (finished() || source.charAt(index) != '"') throw error("Expected an object key");
                String key = string();
                whitespace();
                if (!take(':')) throw error("Expected ':'");
                result.put(key, value());
                whitespace();
                if (take('}')) return result;
                if (!take(',')) throw error("Expected ',' or '}'");
            }
        }

        private List<Object> array() {
            index++;
            List<Object> result = new ArrayList<>();
            whitespace();
            if (take(']')) return result;
            while (true) {
                result.add(value());
                whitespace();
                if (take(']')) return result;
                if (!take(',')) throw error("Expected ',' or ']'");
            }
        }

        private String string() {
            index++;
            StringBuilder result = new StringBuilder();
            while (!finished()) {
                char c = source.charAt(index++);
                if (c == '"') return result.toString();
                if (c != '\\') {
                    if (c < 0x20) throw error("Control character in string");
                    result.append(c);
                    continue;
                }
                if (finished()) throw error("Incomplete escape sequence");
                char escape = source.charAt(index++);
                switch (escape) {
                    case '"', '\\', '/' -> result.append(escape);
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (index + 4 > source.length()) throw error("Incomplete Unicode escape");
                        try {
                            result.append((char) Integer.parseInt(source.substring(index, index + 4), 16));
                        } catch (NumberFormatException ex) {
                            throw error("Invalid Unicode escape");
                        }
                        index += 4;
                    }
                    default -> throw error("Invalid escape sequence");
                }
            }
            throw error("Unterminated string");
        }

        private Object number() {
            int start = index;
            if (take('-')) { /* sign */ }
            while (!finished() && Character.isDigit(source.charAt(index))) index++;
            if (!finished() && source.charAt(index) == '.') {
                index++;
                while (!finished() && Character.isDigit(source.charAt(index))) index++;
            }
            if (!finished() && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
                index++;
                if (!finished() && (source.charAt(index) == '+' || source.charAt(index) == '-')) index++;
                while (!finished() && Character.isDigit(source.charAt(index))) index++;
            }
            if (start == index) throw error("Invalid value");
            String token = source.substring(start, index);
            if (!token.matches("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")) {
                throw error("Invalid number");
            }
            try {
                return new BigDecimal(token);
            } catch (NumberFormatException ex) {
                throw error("Invalid number");
            }
        }

        private Object literal(String expected, Object value) {
            if (!source.startsWith(expected, index)) throw error("Invalid literal");
            index += expected.length();
            return value;
        }

        private boolean take(char expected) {
            if (!finished() && source.charAt(index) == expected) {
                index++;
                return true;
            }
            return false;
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at character " + index);
        }
    }
}
