package com.joako601.repopulse.labeling.domain;

import java.util.Arrays;

/**
 * Size of a pull request by changed lines (additions + deletions). Each bound is exclusive:
 * XS &lt; 10, S &lt; 50, M &lt; 250, L &lt; 1000, XL otherwise.
 */
public enum SizeLabel {
    XS(10, "3cbf00"),
    S(50, "5d9801"),
    M(250, "7f7203"),
    L(1000, "a14c05"),
    XL(Integer.MAX_VALUE, "e10c02");

    public static final String LABEL_PREFIX = "size/";

    private final int upperBoundExclusive;
    private final LabelDefinition label;

    SizeLabel(int upperBoundExclusive, String color) {
        this.upperBoundExclusive = upperBoundExclusive;
        String description = upperBoundExclusive == Integer.MAX_VALUE
                ? "1000 or more changed lines"
                : "Fewer than " + upperBoundExclusive + " changed lines";
        this.label = new LabelDefinition(LABEL_PREFIX + name(), color, description);
    }

    public LabelDefinition label() {
        return label;
    }

    public static SizeLabel of(int additions, int deletions) {
        if (additions < 0 || deletions < 0) {
            throw new IllegalArgumentException("Line counts cannot be negative");
        }
        long changed = (long) additions + deletions;
        return Arrays.stream(values())
                .filter(size -> changed < size.upperBoundExclusive)
                .findFirst()
                .orElse(XL);
    }
}
