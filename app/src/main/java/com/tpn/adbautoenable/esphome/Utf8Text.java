package com.tpn.adbautoenable.esphome;

/** Text helpers for fields that have a limit in bytes. No Android classes. */
public final class Utf8Text {
    private Utf8Text() {}

    /**
     * Cuts the text to at most maxBytes bytes of UTF-8 without splitting a character. A
     * null gives an empty string and a lone surrogate becomes a question mark, so the result can
     * always be written.
     */
    public static String truncate(String text, int maxBytes) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int advance = Character.charCount(cp);
            if (cp >= 0xD800 && cp <= 0xDFFF) {
                cp = '?';
            }
            int length = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes + length > maxBytes) {
                break;
            }
            out.appendCodePoint(cp);
            bytes += length;
            i += advance;
        }
        return out.toString();
    }
}
