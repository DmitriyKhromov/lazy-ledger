package com.lazyledger.common;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Прикладная ошибка, которая превращается в ответ RFC 7807 с полем {@code code}. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<ApiFieldError> errors;
    private final Map<String, Object> extras;

    public ApiException(HttpStatus status, String code, String detail, List<ApiFieldError> errors) {
        this(status, code, detail, errors, Map.of());
    }

    public ApiException(HttpStatus status, String code, String detail, List<ApiFieldError> errors,
                        Map<String, Object> extras) {
        super(detail);
        this.status = status;
        this.code = code;
        this.errors = errors == null ? List.of() : List.copyOf(errors);
        this.extras = extras == null ? Map.of() : Map.copyOf(extras);
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Объект не найден", null);
    }

    public static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, code, detail, null);
    }

    public static ApiException badRequest(String code, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, detail, null);
    }

    public static ApiException unauthorized(String code, String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, code, detail, null);
    }

    public static ApiException validation(List<ApiFieldError> errors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Ошибка валидации запроса", errors);
    }

    public static ApiException validation(String field, String message) {
        return validation(List.of(new ApiFieldError(field, message)));
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<ApiFieldError> errors() {
        return errors;
    }

    /** Дополнительные поля ответа (например, {@code importErrors}). */
    public Map<String, Object> extras() {
        return extras;
    }
}
