package com.joako601.repopulse.health.domain;

/**
 * One measurement of the health of a repository.
 *
 * @param value     in the unit of its type; null if unknown or if it is not a number
 * @param threshold limits used to rate it; null if it is not rated by a number
 * @param detail    why it is unknown, or what the value is made of; null if there is nothing to add
 */
public record Indicator(IndicatorType type, HealthStatus status, Double value, Threshold threshold, String detail) {
}
