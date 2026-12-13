package com.lazyledger.common;

/** Ошибка отдельного поля (схема FieldError в OpenAPI). */
public record ApiFieldError(String field, String message) {
}
