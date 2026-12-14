package vn.medremind.app;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class Plans {
    static final int PENDING = 0;
    static final int TAKEN = 1;
    static final int SKIPPED = 2;
    static final Locale VI = Locale.forLanguageTag("vi-VN");
    static final DateTimeFormatter DATE_TEXT = DateTimeFormatter.ofPattern("dd/MM/uuuu", VI);
    static final DateTimeFormatter TIME_TEXT = DateTimeFormatter.ofPattern("HH:mm", VI);

    record Medicine(long id, String name, String note, String instructions,
                    LocalDate start, LocalDate end, boolean active) {}

    record Rule(long id, Medicine medicine, int minute, int days, LocalDate start,
                LocalDate end, long through) {
        LocalDate firstDay() {
            return start.isAfter(medicine.start()) ? start : medicine.start();
        }

        LocalDate lastDay() {
            if (end == null) return medicine.end();
            if (medicine.end() == null) return end;
            return end.isBefore(medicine.end()) ? end : medicine.end();
        }

        boolean applies(LocalDate day) {
            LocalDate last = lastDay();
            return medicine.active() && !day.isBefore(firstDay())
                    && (last == null || !day.isAfter(last))
                    && (days & (1 << (day.getDayOfWeek().getValue() - 1))) != 0;
        }

        long at(LocalDate day) {
            return day.atTime(LocalTime.of(minute / 60, minute % 60))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }

        long next(long after) {
            if (!medicine.active()) return -1;
            LocalDate day = dateAt(after);
            if (day.isBefore(firstDay())) day = firstDay();
            // A weekly mask always has a match within seven days, unless the plan ends.
            for (int i = 0; i < 8; i++, day = day.plusDays(1)) {
                if (applies(day) && at(day) > after) return at(day);
            }
            return -1;
        }

        Dose dose(LocalDate day) {
            return new Dose(medicine.id() + "/" + day + "/" + minute, id, day, minute,
                    medicine.name(), medicine.note(), medicine.instructions(), PENDING, 0);
        }
    }

    record Dose(String key, long ruleId, LocalDate day, int minute, String name,
                String note, String instructions, int status, long actionAt) {}

    static LocalDate dateAt(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    static String time(int minute) {
        return LocalTime.of(minute / 60, minute % 60).format(TIME_TEXT);
    }

    static String actionTime(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_TEXT);
    }

    static String date(LocalDate day) {
        return day == null ? "Không giới hạn" : day.format(DATE_TEXT);
    }

    static String status(int state) {
        return switch (state) {
            case TAKEN -> "✓ Đã uống";
            case SKIPPED -> "✕ Đã bỏ qua";
            default -> "◷ Chưa uống";
        };
    }

    private Plans() {}
}
