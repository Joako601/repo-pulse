package com.joako601.repopulse.health.domain;

import com.joako601.repopulse.health.domain.Threshold.Direction;

/**
 * What the health of a repository is made of, in the order it is reported.
 */
public enum IndicatorType {
    TIME_TO_MERGE(Area.PULL_REQUESTS, Unit.HOURS, Direction.ABOVE),
    TIME_TO_FIRST_REVIEW(Area.PULL_REQUESTS, Unit.HOURS, Direction.ABOVE),
    MERGED_WITHOUT_REVIEW(Area.PULL_REQUESTS, Unit.PERCENT, Direction.ABOVE),
    LARGE_PULL_REQUESTS(Area.PULL_REQUESTS, Unit.PERCENT, Direction.ABOVE),
    STALE_PULL_REQUESTS(Area.PULL_REQUESTS, Unit.COUNT, Direction.AT_LEAST),
    CONVENTIONAL_TITLES(Area.PULL_REQUESTS, Unit.PERCENT, Direction.BELOW),
    UNRELEASED_CHANGES(Area.RELEASES, Unit.DAYS, Direction.ABOVE),
    DEFAULT_BRANCH_CHECKS(Area.CI, null, null),
    FAILING_PULL_REQUESTS(Area.CI, Unit.COUNT, Direction.AT_LEAST),
    DEPENDENCY_ALERTS(Area.DEPENDENCIES, Unit.COUNT, null),
    TIME_TO_FIRST_RESPONSE(Area.ISSUES, Unit.HOURS, Direction.ABOVE),
    UNANSWERED_ISSUES(Area.ISSUES, Unit.COUNT, Direction.AT_LEAST),
    HISTORY_IMPORT(Area.APP, null, null);

    private final Area area;
    private final Unit unit;
    private final Direction direction;

    IndicatorType(Area area, Unit unit, Direction direction) {
        this.area = area;
        this.unit = unit;
        this.direction = direction;
    }

    public Area area() {
        return area;
    }

    /** Of its value; null if it has none. */
    public Unit unit() {
        return unit;
    }

    /** How its value is compared with the thresholds; null if it is not rated by them. */
    public Direction direction() {
        return direction;
    }

    public enum Area {
        PULL_REQUESTS, RELEASES, CI, DEPENDENCIES, ISSUES, APP
    }

    public enum Unit {
        HOURS, DAYS, PERCENT, COUNT
    }
}
