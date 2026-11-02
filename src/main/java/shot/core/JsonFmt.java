package shot.core;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** JSON pretty-printer with source-position tracking, and a lenient lexer for token colouring. */
public final class JsonFmt {
    private JsonFmt() {}

    public static final byte PLAIN = 0, KEY = 1, STR = 2, NUM = 3, LIT = 4;
    private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

    /** text is the formatted output; src[i] is the index in the input of output char i, or -1 for inserted whitespace. */
    public record Pretty(String text, int[] src) {}

    public static boolean looksLikeJson(String t) {
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!Character.isWhitespace(c) && c != '﻿') return c == '{' || c == '[';
        }
        return false;
    }

    /** Returns null when the input is not valid JSON (callers then keep the raw text). */
    public static Pretty pretty(String in) {
        P p = new P(in);
        try {
            p.ws();
            p.value(0);
            p.ws();
            if (p.i != in.length()) return null;
        } catch (RuntimeException e) {
            return null;
        }
        return new Pretty(p.out.toString(), Arrays.copyOf(p.src, p.n));
    }

    private static final class P {
        final String in;
        int i, n;
        final StringBuilder out = new StringBuilder();
        int[] src = new int[256];

        P(String in) { this.in = in; }

        void emit(char c, int from) {
            if (n == src.length) src = Arrays.copyOf(src, n * 2);
            src[n++] = from;
            out.append(c);
        }

        void nl(int depth) {
            emit('\n', -1);
            for (int k = 0; k < depth * 2; k++) emit(' ', -1);
        }

        void ws() { while (i < in.length() && " \t\r\n﻿".indexOf(in.charAt(i)) >= 0) i++; }

        void expect(char c) {
            if (in.charAt(i) != c) throw new IllegalArgumentException("expected " + c);
            emit(c, i++);
        }

        void value(int depth) {
            if (depth > 100) throw new IllegalArgumentException("too deep");
            char c = in.charAt(i);
            if (c == '{' || c == '[') {
                char close = c == '{' ? '}' : ']';
                emit(c, i++);
                ws();
                if (in.charAt(i) == close) { emit(close, i++); return; }
                while (true) {
                    nl(depth + 1);
                    if (c == '{') {
                        string();
                        ws();
                        expect(':');
                        emit(' ', -1);
                        ws();
                    }
                    value(depth + 1);
                    ws();
                    if (in.charAt(i) == ',') { emit(',', i++); ws(); continue; }
                    nl(depth);
                    expect(close);
                    return;
                }
            } else if (c == '"') {
                string();
            } else if (in.startsWith("true", i) || in.startsWith("false", i) || in.startsWith("null", i)) {
                int len = in.startsWith("false", i) ? 5 : 4;
                for (int k = 0; k < len; k++) emit(in.charAt(i), i++);
            } else {
                Matcher m = NUMBER.matcher(in).region(i, in.length());
                if (!m.lookingAt()) throw new IllegalArgumentException("bad token");
                while (i < m.end()) emit(in.charAt(i), i++);
            }
        }

        void string() {
            expect('"');
            while (true) {
                char c = in.charAt(i);
                if (c < 0x20) throw new IllegalArgumentException("control char in string");
                if (c == '"') { emit(c, i++); return; }
                if (c == '\\') {
                    emit(c, i++);
                    char e = in.charAt(i);
                    if ("\"\\/bfnrt".indexOf(e) >= 0) emit(e, i++);
                    else if (e == 'u') {
                        emit(e, i++);
                        for (int k = 0; k < 4; k++) {
                            if (Character.digit(in.charAt(i), 16) < 0) throw new IllegalArgumentException("bad \\u");
                            emit(in.charAt(i), i++);
                        }
                    } else throw new IllegalArgumentException("bad escape");
                } else emit(c, i++);
            }
        }
    }

    /** Lenient lexer: one style code per char (PLAIN/KEY/STR/NUM/LIT). Strings followed by ':' are keys. */
    public static byte[] styles(String t) {
        byte[] st = new byte[t.length()];
        int i = 0, len = t.length();
        while (i < len) {
            char c = t.charAt(i);
            int j = i + 1;
            byte s = PLAIN;
            if (c == '"') {
                while (j < len && t.charAt(j) != '"' && t.charAt(j) != '\n') j += t.charAt(j) == '\\' ? 2 : 1;
                j = Math.min(len, j + 1);
                int k = j;
                while (k < len && (t.charAt(k) == ' ' || t.charAt(k) == '\t')) k++;
                s = k < len && t.charAt(k) == ':' ? KEY : STR;
            } else if (c == '-' || Character.isDigit(c)) {
                while (j < len && "+-0123456789.eE".indexOf(t.charAt(j)) >= 0) j++;
                s = NUM;
            } else if (Character.isLetter(c)) {
                while (j < len && Character.isLetter(t.charAt(j))) j++;
                String w = t.substring(i, j);
                if (w.equals("true") || w.equals("false") || w.equals("null")) s = LIT;
            }
            Arrays.fill(st, i, Math.min(j, len), s);
            i = j;
        }
        return st;
    }
}
