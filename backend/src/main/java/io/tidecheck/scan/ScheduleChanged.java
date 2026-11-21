package io.tidecheck.scan;

/**
 * Fired inside the schedule transaction; the Quartz sync runs only after the row commits.
 *
 * @param scheduleId affected schedule
 * @param removed    {@code true} when the schedule was deleted
 */
public record ScheduleChanged(Long scheduleId, boolean removed) {
}
