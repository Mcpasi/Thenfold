package de.thenfold.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextDiff {
    private static final String REGIONAL_INDICATOR = "[\\x{1F1E6}-\\x{1F1FF}]";
    // A flag tag sequence has a black flag, up to 30 letter or digit tags, and a cancel tag.
    private static final String TAGGED_FLAG =
            "\\x{1F3F4}[\\x{E0030}-\\x{E0039}\\x{E0061}-\\x{E007A}]{1,30}+\\x{E007F}";
    private static final String KEYCAP = "[0-9#*]\\uFE0F?\\u20E3";
    // The left-right arrow in the head-shaking emoji is a math symbol.
    private static final String EMOJI_COMPONENT = "[\\p{So}\\u2194][\\uFE0E\\uFE0F]?[\\x{1F3FB}-\\x{1F3FF}]?";
    private static final String EMOJI_SEQUENCE = EMOJI_COMPONENT + "(?:\\u200D" + EMOJI_COMPONENT + ")*+";
    private static final String WORD = "(?:(?!" + KEYCAP + ")[\\p{L}\\p{M}\\p{N}_])++";
    private static final Pattern TOKEN = Pattern.compile(
            "\\r\\n|" + REGIONAL_INDICATOR + "{2}|" + TAGGED_FLAG + "|" + KEYCAP
                    + "|" + EMOJI_SEQUENCE + "|" + WORD + "|[ \\t]+|(?s:.)");
    private static final int MAX_MATRIX_CELLS = 1_000_000;

    public enum Kind { UNCHANGED, REMOVED, ADDED }

    public static final class Part {
        private final Kind kind;
        private final String text;

        private Part(Kind kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        public Kind kind() {
            return kind;
        }

        public String text() {
            return text;
        }
    }

    private TextDiff() { }

    public static List<Part> between(String before, String after) {
        if (before.equals(after)) {
            return before.isEmpty() ? Collections.emptyList()
                    : Collections.singletonList(new Part(Kind.UNCHANGED, before));
        }
        List<String> oldTokens = tokens(before);
        List<String> newTokens = tokens(after);
        int start = 0;
        int oldEnd = oldTokens.size();
        int newEnd = newTokens.size();
        while (start < oldEnd && start < newEnd && oldTokens.get(start).equals(newTokens.get(start))) {
            start++;
        }
        while (oldEnd > start && newEnd > start && oldTokens.get(oldEnd - 1).equals(newTokens.get(newEnd - 1))) {
            oldEnd--;
            newEnd--;
        }

        Parts parts = new Parts();
        parts.add(Kind.UNCHANGED, oldTokens, 0, start);
        int oldLength = oldEnd - start;
        int newLength = newEnd - start;
        long cells = (oldLength + 1L) * (newLength + 1L);
        if (oldLength == 0 || newLength == 0 || cells > MAX_MATRIX_CELLS) {
            parts.add(Kind.REMOVED, oldTokens, start, oldEnd);
            parts.add(Kind.ADDED, newTokens, start, newEnd);
        } else {
            compareMiddle(oldTokens.subList(start, oldEnd), newTokens.subList(start, newEnd), parts);
        }
        parts.add(Kind.UNCHANGED, oldTokens, oldEnd, oldTokens.size());
        return parts.finish();
    }

    private static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    private static void compareMiddle(List<String> before, List<String> after, Parts parts) {
        int columns = after.size() + 1;
        int[] lengths = new int[(before.size() + 1) * columns];
        for (int i = before.size() - 1; i >= 0; i--) {
            for (int j = after.size() - 1; j >= 0; j--) {
                int cell = i * columns + j;
                lengths[cell] = before.get(i).equals(after.get(j)) ? 1 + lengths[cell + columns + 1]
                        : Math.max(lengths[cell + columns], lengths[cell + 1]);
            }
        }

        int i = 0;
        int j = 0;
        while (i < before.size() && j < after.size()) {
            int cell = i * columns + j;
            if (before.get(i).equals(after.get(j))) {
                parts.add(Kind.UNCHANGED, before.get(i++));
                j++;
            } else if (lengths[cell + columns] >= lengths[cell + 1]) {
                parts.add(Kind.REMOVED, before.get(i++));
            } else {
                parts.add(Kind.ADDED, after.get(j++));
            }
        }
        parts.add(Kind.REMOVED, before, i, before.size());
        parts.add(Kind.ADDED, after, j, after.size());
    }

    private static final class Parts {
        private final List<Part> parts = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private Kind kind;

        void add(Kind nextKind, List<String> tokens, int from, int to) {
            for (int index = from; index < to; index++) {
                add(nextKind, tokens.get(index));
            }
        }

        void add(Kind nextKind, String token) {
            if (nextKind != kind) {
                flush();
                kind = nextKind;
            }
            text.append(token);
        }

        List<Part> finish() {
            flush();
            return Collections.unmodifiableList(parts);
        }

        private void flush() {
            if (text.length() > 0) {
                parts.add(new Part(kind, text.toString()));
                text.setLength(0);
            }
        }
    }
}
