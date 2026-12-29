package de.thenfold.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextDiff {
    private static final String REGIONAL_INDICATOR = "[\\x{1F1E6}-\\x{1F1FF}]";
    // A flag tag sequence has a black flag, up to 30 letter or digit tags, and a cancel tag.
    private static final String TAGGED_FLAG =
            "\\x{1F3F4}[\\x{E0030}-\\x{E0039}\\x{E0061}-\\x{E007A}]{1,30}+\\x{E007F}";
    private static final String KEYCAP = "[0-9#*]\\uFE0F?\\u20E3";
    // WORD can otherwise absorb keycap digits and ℹ, which Unicode classifies as a letter.
    private static final String WORD_LIKE_EMOJI = "(?:" + KEYCAP + "|\\u2139[\\uFE0E\\uFE0F]?)";
    // Match ‼️ and ⁉️ as units so WORD cannot consume their variation selectors.
    private static final String PUNCTUATION_WITH_SELECTOR = "\\p{P}[\\uFE0E\\uFE0F]";
    // The left-right arrow in the head-shaking emoji is a math symbol.
    private static final String EMOJI_COMPONENT = "[\\p{So}\\u2194][\\uFE0E\\uFE0F]?[\\x{1F3FB}-\\x{1F3FF}]?";
    private static final String EMOJI_SEQUENCE = EMOJI_COMPONENT + "(?:\\u200D" + EMOJI_COMPONENT + ")*+";
    private static final String WORD = "(?:(?!" + WORD_LIKE_EMOJI + ")[\\p{L}\\p{M}\\p{N}_])++";
    private static final Pattern TOKEN = Pattern.compile(
            "\\r\\n|" + REGIONAL_INDICATOR + "{2}|" + TAGGED_FLAG + "|" + WORD_LIKE_EMOJI
                    + "|" + EMOJI_SEQUENCE + "|" + PUNCTUATION_WITH_SELECTOR
                    + "|(" + WORD + ")|[ \\t]+|(?s:.)");
    private static final int MAX_MATRIX_CELLS = 1_000_000;
    private static final int MAX_SPARSE_EDITS = 64;
    private static final Predicate<String> SPACING = token -> Character.isWhitespace(token.charAt(0));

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

    /** Count the same word tokens used by the comparison, skipping whole emoji and punctuation. */
    static int wordCount(String text) {
        Matcher matcher = TOKEN.matcher(text);
        int count = 0;
        while (matcher.find()) {
            if (matcher.start(1) >= 0) {
                count++;
            }
        }
        return count;
    }

    public static List<Part> between(String before, String after) {
        if (before.equals(after)) {
            return before.isEmpty() ? Collections.emptyList()
                    : Collections.singletonList(new Part(Kind.UNCHANGED, before));
        }
        if (before.isEmpty() || after.isEmpty()) {
            return Collections.singletonList(before.isEmpty()
                    ? new Part(Kind.ADDED, after) : new Part(Kind.REMOVED, before));
        }
        Parts parts = new Parts();
        compareTokens(tokens(before), tokens(after), parts);
        return parts.finish();
    }

    private static int commonPrefix(List<String> before, List<String> after) {
        int start = 0;
        while (start < before.size() && start < after.size() && before.get(start).equals(after.get(start))) {
            start++;
        }
        return start;
    }

    private static int commonSuffix(List<String> before, List<String> after, int start) {
        int length = 0;
        int limit = Math.min(before.size(), after.size()) - start;
        while (length < limit
                && before.get(before.size() - 1 - length).equals(after.get(after.size() - 1 - length))) {
            length++;
        }
        return length;
    }

    private static void compareTokens(List<String> before, List<String> after, Parts parts) {
        int start = commonPrefix(before, after);
        int suffix = commonSuffix(before, after, start);
        int oldEnd = before.size() - suffix;
        parts.add(Kind.UNCHANGED, before, 0, start);
        compareMiddle(before.subList(start, oldEnd), after.subList(start, after.size() - suffix), parts);
        parts.add(Kind.UNCHANGED, before, oldEnd, before.size());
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
        if (!before.isEmpty() && !after.isEmpty()) {
            long cells = (before.size() + 1L) * (after.size() + 1L);
            if (cells <= MAX_MATRIX_CELLS) {
                compareWithMatrix(before, after, parts);
                return;
            }
            if (compareLargeEdit(before, after, parts)) {
                return;
            }
            // Verify that only spacing changed before emitting any parts, so a failed match can fall back.
            if (compareIgnoring(before, after, SPACING, null)) {
                compareIgnoring(before, after, SPACING, parts);
                return;
            }
            if (compareSharedWords(before, after, parts)) {
                return;
            }
        }
        parts.add(Kind.REMOVED, before, 0, before.size());
        parts.add(Kind.ADDED, after, 0, after.size());
    }

    private static void compareWithMatrix(List<String> before, List<String> after, Parts parts) {
        int columns = after.size() + 1;
        // Prefer matching a word over any number of emoji, punctuation or whitespace tokens.
        // The maximum score is still bounded by the number of cells in the matrix.
        int wordWeight = Math.min(before.size(), after.size()) + 1;
        int[] scores = new int[(before.size() + 1) * columns];
        for (int i = before.size() - 1; i >= 0; i--) {
            String token = before.get(i);
            int weight = wordCount(token) == 0 ? 1 : wordWeight;
            for (int j = after.size() - 1; j >= 0; j--) {
                int cell = i * columns + j;
                scores[cell] = token.equals(after.get(j)) ? weight + scores[cell + columns + 1]
                        : Math.max(scores[cell + columns], scores[cell + 1]);
            }
        }

        int i = 0;
        int j = 0;
        while (i < before.size() && j < after.size()) {
            int cell = i * columns + j;
            if (before.get(i).equals(after.get(j))) {
                parts.add(Kind.UNCHANGED, before.get(i++));
                j++;
            } else if (scores[cell + columns] >= scores[cell + 1]) {
                parts.add(Kind.REMOVED, before.get(i++));
            } else {
                parts.add(Kind.ADDED, after.get(j++));
            }
        }
        parts.add(Kind.REMOVED, before, i, before.size());
        parts.add(Kind.ADDED, after, j, after.size());
    }

    private static boolean compareLargeEdit(List<String> before, List<String> after, Parts parts) {
        int oldLength = before.size();
        int newLength = after.size();
        if (Math.abs(oldLength - newLength) > MAX_SPARSE_EDITS) {
            // Pure insertions or deletions can still be matched in linear time beyond the edit limit.
            return oldLength < newLength
                    ? compareSubsequence(before, after, Kind.ADDED, parts)
                    : compareSubsequence(after, before, Kind.REMOVED, parts);
        }

        List<Edit> path = sparseEdits(before, after);
        if (path == null) {
            return false;
        }
        // A shortest path can match punctuation at the expense of an unchanged word.
        // Matching words first can only help if the path both removes and adds the same word.
        if (removesAndAddsWord(path) && compareSharedWords(before, after, parts)) {
            return true;
        }
        for (Edit edit : path) {
            parts.add(edit.kind, edit.token);
            parts.add(Kind.UNCHANGED, edit.unchanged, 0, edit.unchanged.size());
        }
        return true;
    }

    private static boolean removesAndAddsWord(List<Edit> path) {
        Set<String> removed = new HashSet<>();
        for (Edit edit : path) {
            if (edit.kind == Kind.REMOVED) {
                removed.add(edit.token);
            }
        }
        return path.stream().anyMatch(edit -> edit.kind == Kind.ADDED
                && removed.contains(edit.token) && wordCount(edit.token) > 0);
    }

    private static List<Edit> sparseEdits(List<String> before, List<String> after) {
        int oldLength = before.size();
        int newLength = after.size();
        // Myers' diff tracks how far each combination of additions and removals can reach.
        List<int[]> reaches = new ArrayList<>();
        reaches.add(new int[]{0}); // The common prefix has already been removed.
        for (int edits = 1; edits <= MAX_SPARSE_EDITS; edits++) {
            int[] previous = reaches.get(edits - 1);
            int[] current = new int[edits + 1];
            reaches.add(current);
            for (int removals = 0; removals <= edits; removals++) {
                int oldEnd = takesAddition(previous, removals) ? previous[removals] : previous[removals - 1] + 1;
                int newEnd = oldEnd - removals + (edits - removals);
                while (oldEnd < oldLength && newEnd < newLength && before.get(oldEnd).equals(after.get(newEnd))) {
                    oldEnd++;
                    newEnd++;
                }
                current[removals] = oldEnd;
                if (oldEnd == oldLength && newEnd == newLength) {
                    List<Edit> path = new ArrayList<>(edits);
                    appendEditPath(before, after, reaches, edits, removals, path);
                    return path;
                }
            }
        }
        return null;
    }

    private static boolean compareSharedWords(List<String> before, List<String> after, Parts parts) {
        // Discard punctuation and words unique to one version before looking for matches in order.
        Set<String> shared = new HashSet<>(before);
        shared.retainAll(new HashSet<>(after));
        shared.removeIf(token -> wordCount(token) == 0);
        if (shared.isEmpty()) {
            return false;
        }
        List<String> oldWords = new ArrayList<>(before);
        List<String> newWords = new ArrayList<>(after);
        oldWords.retainAll(shared);
        newWords.retainAll(shared);
        List<String> matches = new ArrayList<>();
        matchWords(oldWords, newWords, matches);

        // A longest common subsequence leaves no shared words in the gaps between matches.
        int oldStart = 0;
        int newStart = 0;
        for (String word : matches) {
            int oldMatch = oldStart + before.subList(oldStart, before.size()).indexOf(word);
            int newMatch = newStart + after.subList(newStart, after.size()).indexOf(word);
            compareTokens(before.subList(oldStart, oldMatch), after.subList(newStart, newMatch), parts);
            parts.add(Kind.UNCHANGED, word);
            oldStart = oldMatch + 1;
            newStart = newMatch + 1;
        }
        compareTokens(before.subList(oldStart, before.size()), after.subList(newStart, after.size()), parts);
        return true;
    }

    // Hirschberg's algorithm finds an ordered match using two rows of scores instead of a full matrix.
    private static void matchWords(List<String> before, List<String> after, List<String> matches) {
        int start = commonPrefix(before, after);
        int suffix = commonSuffix(before, after, start);
        int oldEnd = before.size() - suffix;
        matches.addAll(before.subList(0, start));
        List<String> oldWords = before.subList(start, oldEnd);
        List<String> newWords = after.subList(start, after.size() - suffix);
        if (oldWords.size() >= newWords.size()) {
            matchMiddleWords(oldWords, newWords, matches);
        } else {
            matchMiddleWords(newWords, oldWords, matches);
        }
        matches.addAll(before.subList(oldEnd, before.size()));
    }

    private static void matchMiddleWords(List<String> longer, List<String> shorter, List<String> matches) {
        if (shorter.isEmpty()) {
            return;
        }
        if (isSubsequence(shorter, longer)) {
            matches.addAll(shorter);
            return;
        }
        if (shorter.size() == 1) {
            return;
        }
        // A few changes to repeated words can leave a long middle on both sides.
        // Reuse the bounded search before resorting to quadratic word matching.
        if ((long) longer.size() * shorter.size() > MAX_MATRIX_CELLS) {
            List<Edit> path = sparseEdits(longer, shorter);
            if (path != null) {
                for (Edit edit : path) {
                    matches.addAll(edit.unchanged);
                }
                return;
            }
        }
        int middle = longer.size() / 2;
        List<String> left = longer.subList(0, middle);
        List<String> right = longer.subList(middle, longer.size());
        int split = bestSplit(left, right, shorter);
        matchWords(left, shorter.subList(0, split), matches);
        matchWords(right, shorter.subList(split, shorter.size()), matches);
    }

    private static int bestSplit(List<String> left, List<String> right, List<String> after) {
        int[] prefix = matchLengths(left, after, false);
        int[] suffix = matchLengths(right, after, true);
        int split = 0;
        for (int j = 1; j <= after.size(); j++) {
            if (prefix[j] + suffix[after.size() - j] > prefix[split] + suffix[after.size() - split]) {
                split = j;
            }
        }
        return split;
    }

    private static int[] matchLengths(List<String> before, List<String> after, boolean reverse) {
        int[] lengths = new int[after.size() + 1];
        for (int i = 0; i < before.size(); i++) {
            String word = before.get(reverse ? before.size() - 1 - i : i);
            int diagonal = 0;
            for (int j = 1; j <= after.size(); j++) {
                int previous = lengths[j];
                lengths[j] = word.equals(after.get(reverse ? after.size() - j : j - 1))
                        ? diagonal + 1 : Math.max(previous, lengths[j - 1]);
                diagonal = previous;
            }
        }
        return lengths;
    }

    private static boolean compareIgnoring(List<String> before, List<String> after, Predicate<String> skip, Parts parts) {
        int i = 0;
        int j = 0;
        while (i < before.size() || j < after.size()) {
            Kind kind;
            String token;
            if (i < before.size() && j < after.size() && before.get(i).equals(after.get(j))) {
                kind = Kind.UNCHANGED;
                token = before.get(i++);
                j++;
            } else if (i < before.size() && skip.test(before.get(i))) {
                kind = Kind.REMOVED;
                token = before.get(i++);
            } else if (j < after.size() && skip.test(after.get(j))) {
                kind = Kind.ADDED;
                token = after.get(j++);
            } else {
                return false;
            }
            if (parts != null) {
                parts.add(kind, token);
            }
        }
        return true;
    }

    private static boolean isSubsequence(List<String> shorter, List<String> longer) {
        int matched = 0;
        for (String token : longer) {
            if (matched < shorter.size() && token.equals(shorter.get(matched))) {
                matched++;
            }
        }
        return matched == shorter.size();
    }

    private static boolean compareSubsequence(List<String> shorter, List<String> longer, Kind change, Parts parts) {
        // Verify the whole match before writing any parts so a failed match leaves the fallback intact.
        if (!isSubsequence(shorter, longer)) {
            return false;
        }

        int matched = 0;
        for (String token : longer) {
            if (matched < shorter.size() && token.equals(shorter.get(matched))) {
                parts.add(Kind.UNCHANGED, token);
                matched++;
            } else {
                parts.add(change, token);
            }
        }
        return true;
    }

    private static boolean takesAddition(int[] previous, int removals) {
        return removals == 0 || (removals < previous.length && previous[removals - 1] < previous[removals]);
    }

    private static void appendEditPath(List<String> before, List<String> after, List<int[]> reaches,
                                       int edits, int removals, List<Edit> path) {
        if (edits == 0) {
            return;
        }
        int[] previous = reaches.get(edits - 1);
        boolean added = takesAddition(previous, removals);
        int previousRemovals = added ? removals : removals - 1;
        int oldEnd = previous[previousRemovals];
        appendEditPath(before, after, reaches, edits - 1, previousRemovals, path);
        int end = reaches.get(edits)[removals];
        if (added) {
            int previousAdditions = edits - 1 - previousRemovals;
            int newEnd = oldEnd - previousRemovals + previousAdditions;
            path.add(new Edit(Kind.ADDED, after.get(newEnd), before.subList(oldEnd, end)));
        } else {
            path.add(new Edit(Kind.REMOVED, before.get(oldEnd), before.subList(oldEnd + 1, end)));
        }
    }

    /** One insertion or deletion and the run of unchanged tokens that follows it. */
    private static final class Edit {
        final Kind kind;
        final String token;
        final List<String> unchanged;

        Edit(Kind kind, String token, List<String> unchanged) {
            this.kind = kind;
            this.token = token;
            this.unchanged = unchanged;
        }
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
