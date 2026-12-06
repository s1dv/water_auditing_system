package com.wateraudit.web;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal pure-Java JSON utility (zero external libraries) for building JSON responses
 * and parsing simple flat JSON request payloads.
 */
public final class JsonUtil {

    private JsonUtil() {
    }

    public static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    public static String errorJson(String message) {
        return "{\"error\":" + quote(message == null ? "Unknown error" : message) + "}";
    }

    /**
     * Parses a flat JSON object like {"id":"A-101","occupants":4} into a string map.
     */
    public static Map<String, String> parseObject(String json) {
        Map<String, String> result = new LinkedHashMap<>();
        if (json == null) {
            return result;
        }
        String s = json.trim();
        if (s.isEmpty() || "{}".equals(s)) {
            return result;
        }
        if (!s.startsWith("{") || !s.endsWith("}")) {
            throw new IllegalArgumentException("Request body must be a JSON object.");
        }

        int i = 1;
        int len = s.length() - 1;
        while (i < len) {
            i = skipWhitespace(s, i, len);
            if (i >= len) break;
            if (s.charAt(i) == ',') {
                i++;
                continue;
            }
            if (s.charAt(i) != '"') {
                throw new IllegalArgumentException("Invalid JSON key.");
            }
            int keyEnd = findStringEnd(s, i + 1, len);
            String key = unescape(s.substring(i + 1, keyEnd));
            i = skipWhitespace(s, keyEnd + 1, len);
            if (i >= len || s.charAt(i) != ':') {
                throw new IllegalArgumentException("Expected ':' after JSON key.");
            }
            i = skipWhitespace(s, i + 1, len);
            if (i >= len) {
                throw new IllegalArgumentException("Missing JSON value.");
            }

            if (s.charAt(i) == '"') {
                int valEnd = findStringEnd(s, i + 1, len);
                result.put(key, unescape(s.substring(i + 1, valEnd)));
                i = valEnd + 1;
            } else {
                int valStart = i;
                while (i < len && s.charAt(i) != ',' && !Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
                String raw = s.substring(valStart, i);
                result.put(key, "null".equals(raw) ? "" : raw);
            }
        }
        return result;
    }

    private static int skipWhitespace(String s, int i, int len) {
        while (i < len && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int findStringEnd(String s, int i, int len) {
        while (i < len) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == '"') {
                return i;
            }
            i++;
        }
        throw new IllegalArgumentException("Unterminated JSON string.");
    }

    private static String unescape(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                char next = raw.charAt(++i);
                switch (next) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
