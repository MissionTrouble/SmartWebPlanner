
package com.smartwebplanner.tools;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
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

    public static List<LocalDateTime> generate(
            LocalDateTime first,
            String frequency,
            LocalDate repeatUntil) throws ToolError {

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
                throw ToolError.badRequest(
                    "A recurring series cannot exceed "
                    + MAX_OCCURRENCES + " occurrences."
                );
            }

            occurrences.add(current);
        }

        return occurrences;
    }
}
