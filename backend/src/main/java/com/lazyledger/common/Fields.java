package com.lazyledger.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Накопитель ошибок валидации полей запроса. */
public final class Fields {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final List<ApiFieldError> errors = new ArrayList<>();

    /** Имя/подстрока: обрезка пробелов, длина 1..max. */
    public String text(String field, String raw, int max) {
        if (raw == null) {
            errors.add(new ApiFieldError(field, "Поле обязательно"));
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            errors.add(new ApiFieldError(field, "Значение не должно быть пустым"));
        } else if (value.length() > max) {
            errors.add(new ApiFieldError(field, "Максимальная длина " + max + " символов"));
        }
        return value;
    }

    public String email(String field, String raw) {
        if (raw == null) {
            errors.add(new ApiFieldError(field, "Поле обязательно"));
            return null;
        }
        String value = raw.trim().toLowerCase();
        if (value.length() > 254 || !EMAIL.matcher(value).matches()) {
            errors.add(new ApiFieldError(field, "Некорректный email"));
        }
        return value;
    }

    public void length(String field, String value, int min, int max) {
        if (value == null) {
            errors.add(new ApiFieldError(field, "Поле обязательно"));
        } else if (value.length() < min || value.length() > max) {
            errors.add(new ApiFieldError(field, "Длина должна быть от " + min + " до " + max + " символов"));
        }
    }

    public void required(String field, Object value) {
        if (value == null) {
            errors.add(new ApiFieldError(field, "Поле обязательно"));
        }
    }

    public void add(String field, String message) {
        errors.add(new ApiFieldError(field, message));
    }

    public void check() {
        if (!errors.isEmpty()) {
            throw ApiException.validation(errors);
        }
    }
}
