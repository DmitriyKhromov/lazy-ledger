package com.lazyledger.common;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Единый формат ошибок RFC 7807 с полями {@code code} и {@code errors}. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Ограничение БД, нарушение которого означает гонку проверки уникальности. */
    private static final Map<String, String[]> CONSTRAINTS = Map.of(
            "transfers_outgoing_uk", new String[] {"TRANSACTION_ALREADY_IN_TRANSFER", "Операция уже состоит в переводе"},
            "transfers_incoming_uk", new String[] {"TRANSACTION_ALREADY_IN_TRANSFER", "Операция уже состоит в переводе"},
            "users_email_uk", new String[] {"EMAIL_ALREADY_EXISTS", "Пользователь с таким email уже существует"},
            "categories_user_name_uk", new String[] {"CATEGORY_NAME_TAKEN", "Категория с таким названием уже существует"},
            "categories_account_name_uk", new String[] {"CATEGORY_NAME_TAKEN", "Категория с таким названием уже существует"},
            "invitations_pending_account_uk", new String[] {"INVITATION_PENDING", "На счёте уже есть активное приглашение"});

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException e) {
        return problem(e.status(), e.code(), e.getMessage(), e);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException e) {
        String message = String.valueOf(e.getMostSpecificCause().getMessage());
        for (Map.Entry<String, String[]> entry : CONSTRAINTS.entrySet()) {
            if (message.contains(entry.getKey())) {
                return problem(HttpStatus.CONFLICT, entry.getValue()[0], entry.getValue()[1], null);
            }
        }
        log.error("Нарушение ограничения БД", e);
        return problem(HttpStatus.CONFLICT, "CONFLICT", "Конфликт данных", null);
    }

    /** Превышение лимита multipart (IMP-002): 413 с кодом FILE_TOO_LARGE. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, "Файл больше 5 МБ");
        pd.setProperty("code", "FILE_TOO_LARGE");
        return handleExceptionInternal(ex, pd, headers, HttpStatus.PAYLOAD_TOO_LARGE, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleAny(Exception e) throws Exception {
        if (e instanceof AccessDeniedException || e instanceof AuthenticationException) {
            throw e;
        }
        log.error("Необработанная ошибка", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Внутренняя ошибка сервера", null);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response != null && response.getBody() instanceof ProblemDetail pd
                && (pd.getProperties() == null || !pd.getProperties().containsKey("code"))) {
            pd.setProperty("code", defaultCode(status));
        }
        return response;
    }

    private static String defaultCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "VALIDATION_ERROR";
            case 401 -> "UNAUTHORIZED";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 413 -> "FILE_TOO_LARGE";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            default -> "ERROR";
        };
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail, ApiException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(status.getReasonPhrase());
        pd.setProperty("code", code);
        if (e != null && !e.errors().isEmpty()) {
            pd.setProperty("errors", e.errors());
        }
        if (e != null) {
            e.extras().forEach(pd::setProperty);
        }
        return ResponseEntity.status(status).body(pd);
    }
}
