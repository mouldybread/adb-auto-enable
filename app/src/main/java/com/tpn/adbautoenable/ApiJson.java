package com.tpn.adbautoenable;

/** Builds the JSON bodies returned by {@link WebServer}, escaping every string value. */
final class ApiJson {
    private ApiJson() {
    }

    /** Returns {@code value} as a quoted JSON string. A null value becomes an empty string. */
    static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        sb.append("\\u");
                        for (int pad = hex.length(); pad < 4; pad++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    static String success(String message) {
        return "{\"success\":true,\"message\":" + quote(message) + "}";
    }

    static String failure(String message) {
        return "{\"success\":false,\"message\":" + quote(message) + "}";
    }

    static String error(String message) {
        return "{\"error\":" + quote(message) + "}";
    }
}
