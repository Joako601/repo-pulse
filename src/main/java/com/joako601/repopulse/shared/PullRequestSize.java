package com.joako601.repopulse.shared;

/**
 * Size of a pull request by changed lines (additions + deletions). Each bound is exclusive:
 * XS &lt; 10, S &lt; 50, M &lt; 250, L &lt; 1000, XL otherwise. Labels and metrics share it so that
 * they always agree.
 */
public enum PullRequestSize {
    XS(10),
    S(50),
    M(250),
    L(1000),
    XL(Integer.MAX_VALUE);

    private final int upperBoundExclusive;

    PullRequestSize(int upperBoundExclusive) {
        this.upperBoundExclusive = upperBoundExclusive;
    }

    public int upperBoundExclusive() {
        return upperBoundExclusive;
    }

    public static PullRequestSize of(int additions, int deletions) {
        if (additions < 0 || deletions < 0) {
            throw new IllegalArgumentException("Line counts cannot be negative");
        }
        long changed = (long) additions + deletions;
        for (PullRequestSize size : values()) {
            if (changed < size.upperBoundExclusive) {
                return size;
            }
        }
        return XL;
    }
}
