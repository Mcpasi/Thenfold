package de.thenfold.core;

final class UnicodeCharacters {
    private UnicodeCharacters() { }

    static boolean isVariationSelector(int codePoint) {
        return (codePoint >= 0x180B && codePoint <= 0x180D) || codePoint == 0x180F
                || (codePoint >= 0xFE00 && codePoint <= 0xFE0F)
                || (codePoint >= 0xE0100 && codePoint <= 0xE01EF);
    }
}
