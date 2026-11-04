package ua.mk.svitlo;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** A notification refers to a calendar date, not a relative "tomorrow" saved at posting time. */
final class ScheduleLink {
    private ScheduleLink() {}

    static int day(String date, LocalDate today, int fallback) {
        if (date != null) {
            try {
                long days = ChronoUnit.DAYS.between(today, LocalDate.parse(date));
                return (int) Math.max(0, Math.min(1, days));
            } catch (java.time.format.DateTimeParseException ignored) {
            }
        }
        return Math.max(0, Math.min(1, fallback));
    }

    static String identity(long dom, LocalDate date) {
        return "svitlo://schedule/" + dom + "/" + date;
    }
}
