package com.joako601.repopulse.labeling.domain;

import com.joako601.repopulse.shared.PullRequestSize;

/**
 * The label of each {@link PullRequestSize}.
 */
public enum SizeLabel {
    XS(PullRequestSize.XS, "3cbf00"),
    S(PullRequestSize.S, "5d9801"),
    M(PullRequestSize.M, "7f7203"),
    L(PullRequestSize.L, "a14c05"),
    XL(PullRequestSize.XL, "e10c02");

    public static final String LABEL_PREFIX = "size/";

    private final LabelDefinition label;

    SizeLabel(PullRequestSize size, String color) {
        String description = size == PullRequestSize.XL
                ? PullRequestSize.L.upperBoundExclusive() + " or more changed lines"
                : "Fewer than " + size.upperBoundExclusive() + " changed lines";
        this.label = new LabelDefinition(LABEL_PREFIX + size.name(), color, description);
    }

    public LabelDefinition label() {
        return label;
    }

    public static SizeLabel of(int additions, int deletions) {
        return valueOf(PullRequestSize.of(additions, deletions).name());
    }
}
