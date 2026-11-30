
package com.smartwebplanner.tools;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;


public final class Recurrence {
    public static final Set<String> FREQUENCIES =
            Set.of("daily", "weekly", "biweekly", "monthly");

    public static final int MAX_OCCURRENCES = 366;

    private Recurrence() {}

    public static LocalDate parseEndDate(
            LocalDateTime first,
            String value) throws ToolError {

        if (first == null){
            throw ToolError.badRequest("A recurring entry requires a date first.");
        }

        if (value == null || value.isBlank()){
            throw ToolError.badRequest("A recurring entry requires a repeat_until date.");
        }

        LocalDate repeatUntil;

        try {
            repeatUntil = LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw ToolError.badRequest(
                "repeat_until must use YYYY-MM-DD format."
            );
        }

        if (repeatUntil.isBefore(first.toLocalDate())) {
            throw ToolError.badRequest(
                "repeat_until cannot be before the first date."
            );
        }

        return repeatUntil;
    }

    /**
     * Weekdays from text like "mon,wed,fri", "Tue/Thu" or "monday wednesday".
     * Each name can be shortened to any unambiguous prefix of 2+ letters
     * ("tu", "th", "sa", "su"). Returns null when value is null or blank.
     */
    public static Set<DayOfWeek> parseDays(String value) throws ToolError {
        if (value == null || value.isBlank()) return null;
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String token : value.toLowerCase(Locale.ROOT).split("[\\s,;/&+]+|\\band\\b")) {
            if (token.isBlank()) continue;
            DayOfWeek match = null;
            for (DayOfWeek d : DayOfWeek.values()) {
                if (token.length() >= 2 && d.name().toLowerCase(Locale.ROOT).startsWith(token)) {
                    if (match != null) { match = null; break; } // ambiguous
                    match = d;
                }
            }
            if (match == null) {
                throw ToolError.badRequest(
                    "days must be weekday names like \"mon,wed,fri\" (could not read \"" + token + "\").");
            }
            days.add(match);
        }
        if (days.isEmpty()) throw ToolError.badRequest("days must name at least one weekday.");
        return days;
    }

    public static List<LocalDateTime> generate(
            LocalDateTime first,
            String frequency,
            LocalDate repeatUntil) throws ToolError {
        return generate(first, frequency, repeatUntil, null);
    }

    /**
     * Occurrence starts from first through repeatUntil (inclusive). With days
     * (weekly or biweekly only), the series repeats on each of those weekdays
     * at first's time of day, starting from first's week; occurrences before
     * first are skipped, so first itself need not fall on one of the days.
     */
    public static List<LocalDateTime> generate(
            LocalDateTime first,
            String frequency,
            LocalDate repeatUntil,
            Set<DayOfWeek> days) throws ToolError {

        if (days != null) {
            if (!frequency.equals("weekly") && !frequency.equals("biweekly")) {
                throw ToolError.badRequest("days can only be used with a weekly or biweekly frequency.");
            }
            return generateOnDays(first, frequency.equals("biweekly") ? 2 : 1, repeatUntil, days);
        }

        List<LocalDateTime> occurrences = new ArrayList<>();

        for (int i = 0; ; i++) {

            LocalDateTime current = switch (frequency) {
                case "daily" -> first.plusDays(i);
                case "weekly" -> first.plusWeeks(i);
                case "biweekly" -> first.plusWeeks(2L * i);
                case "monthly" -> first.plusMonths(i);

                default -> throw ToolError.badRequest(
                    "Invalid recurrence frequency."
                );
            };

            if (current.toLocalDate().isAfter(repeatUntil)) {
                break;
            }

            if (occurrences.size() >= MAX_OCCURRENCES) {
                throw tooMany();
            }

            occurrences.add(current);
        }

        return occurrences;
    }

    private static List<LocalDateTime> generateOnDays(
            LocalDateTime first, int weekStep, LocalDate repeatUntil, Set<DayOfWeek> days) throws ToolError {
        List<LocalDateTime> occurrences = new ArrayList<>();
        LocalDate firstDate = first.toLocalDate();
        LocalDate monday = firstDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        for (LocalDate week = monday; !week.isAfter(repeatUntil); week = week.plusWeeks(weekStep)) {
            for (DayOfWeek day : days) { // EnumSet iterates Monday..Sunday
                LocalDate date = week.plusDays(day.getValue() - 1L);
                if (date.isBefore(firstDate)) continue;
                if (date.isAfter(repeatUntil)) break;
                if (occurrences.size() >= MAX_OCCURRENCES) throw tooMany();
                occurrences.add(date.atTime(first.toLocalTime()));
            }
        }

        if (occurrences.isEmpty()) {
            throw ToolError.badRequest("No occurrences fall between the first date and repeat_until.");
        }
        return occurrences;
    }

    private static ToolError tooMany() {
        return ToolError.badRequest(
            "A recurring series cannot exceed " + MAX_OCCURRENCES + " occurrences.");
    }
}
