package com.lazyledger.common;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.regex.Pattern;

/** Разбор календарного месяца в формате {@code YYYY-MM}. */
public final class Months {

    private static final Pattern FORMAT = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    private Months() {
    }

    /** Возвращает месяц или бросает 400 VALIDATION_ERROR для поля {@code field}. */
    public static YearMonth parse(String field, String raw) {
        if (raw == null || !FORMAT.matcher(raw).matches()) {
            throw ApiException.validation(field, "Месяц должен быть в формате ГГГГ-ММ, например 2026-09");
        }
        return YearMonth.parse(raw);
    }

    public static LocalDate firstDay(YearMonth month) {
        return month.atDay(1);
    }

    public static LocalDate lastDay(YearMonth month) {
        return month.atEndOfMonth();
    }
}
