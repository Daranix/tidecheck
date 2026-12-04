package io.tidecheck.feature.scheduling.application;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Translates the five-field UNIX cron dialect accepted by the API into the six-field
 * expression Quartz requires, including the day-of-week renumbering
 * (UNIX 0/7 = Sunday ... 6 = Saturday, Quartz 1 = Sunday ... 7 = Saturday).
 *
 * <p>Quartz rejects an expression that constrains both day-of-month and day-of-week, so
 * exactly one of the two is kept: a constrained day-of-week wins and clears the
 * day-of-month field to {@code ?}. The day-of-week field is expanded into an explicit
 * day list before remapping; a naive offset shift would silently change step
 * expressions such as {@code *}{@code /3}.
 */
public final class QuartzCron {

    private static final String[] DAY_NAMES = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
    private static final int DAYS_IN_WEEK = 7;
    private static final String NO_SPECIFIC_VALUE = "?";

    private QuartzCron() {
    }

    /**
     * Converts {@code minute hour day-of-month month day-of-week} into a Quartz expression
     * with a zero seconds field.
     *
     * @throws IllegalArgumentException when the expression is not a valid UNIX cron
     */
    public static String toQuartz(String unixExpression) {
        ScheduleService.validate(unixExpression);
        String[] fields = unixExpression.trim().split("\\s+");
        boolean weekly = !isWildcard(fields[4]);
        String dayOfMonth = weekly ? NO_SPECIFIC_VALUE : fields[2];
        String dayOfWeek = weekly ? mapDayOfWeek(fields[4]) : NO_SPECIFIC_VALUE;
        return "0 " + fields[0] + " " + fields[1] + " " + dayOfMonth + " " + fields[3]
                + " " + dayOfWeek;
    }

    static boolean isWildcard(String field) {
        String trimmed = field.trim();
        return "*".equals(trimmed) || NO_SPECIFIC_VALUE.equals(trimmed);
    }

    static String mapDayOfWeek(String field) {
        String trimmed = field.trim();
        if ("*".equals(trimmed) || "?".equals(trimmed)) {
            return trimmed;
        }
        Set<Integer> days = new TreeSet<>();
        for (String part : trimmed.split(",")) {
            days.addAll(expand(part));
        }
        if (days.isEmpty()) {
            throw malformed(trimmed);
        }
        StringBuilder mapped = new StringBuilder();
        for (Integer day : days) {
            if (mapped.length() > 0) {
                mapped.append(',');
            }
            // Quartz numbers Sunday as 1 and Saturday as 7.
            mapped.append(day == 0 ? 1 : day + 1);
        }
        return mapped.toString();
    }

    private static Set<Integer> expand(String part) {
        String token = part.trim();
        if (token.isEmpty()) {
            throw malformed(part);
        }
        String range = token;
        int step = 1;
        int slash = token.indexOf('/');
        if (slash >= 0) {
            range = token.substring(0, slash);
            step = parseValue(token.substring(slash + 1));
            if (step <= 0) {
                throw malformed(part);
            }
        }

        int start;
        int end;
        if ("*".equals(range)) {
            start = 0;
            end = DAYS_IN_WEEK - 1;
        } else if (range.contains("-")) {
            String[] bounds = range.split("-", -1);
            if (bounds.length != 2) {
                throw malformed(part);
            }
            start = parseValue(bounds[0]);
            end = parseValue(bounds[1]);
        } else {
            start = parseValue(range);
            // "a/s" means every s days starting at a; a bare "a" selects one day.
            end = slash >= 0 ? DAYS_IN_WEEK : start;
        }

        if (start < 0 || end > DAYS_IN_WEEK || start > end) {
            throw malformed(part);
        }
        Set<Integer> days = new TreeSet<>();
        for (int day = start; day <= end; day += step) {
            days.add(day % DAYS_IN_WEEK);
        }
        return days;
    }

    private static int parseValue(String raw) {
        String value = raw.trim().toUpperCase(Locale.ROOT);
        for (int index = 0; index < DAY_NAMES.length; index++) {
            if (DAY_NAMES[index].equals(value)) {
                return index;
            }
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw malformed(raw);
        }
    }

    private static IllegalArgumentException malformed(String field) {
        return new IllegalArgumentException("Malformed cron day-of-week field: " + field);
    }
}
