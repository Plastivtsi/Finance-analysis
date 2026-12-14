package com.spendwise.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Єдиний обробник помилок: усі відповіді з помилками (включно з 500) мають формат application/problem+json.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> handleApi(ApiException ex, HttpServletRequest req) {
        return Problems.response(ex.getStatus().value(), ex.getCode(), ex.getTitle(), ex.getMessage(), req,
                ex.getErrors(), ex.getRetryAfterSeconds());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.computeIfAbsent(fe.getField(), k -> new java.util.ArrayList<>())
                    .add(fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "Некоректне значення");
        }
        ex.getBindingResult().getGlobalErrors().forEach(ge ->
                errors.computeIfAbsent("request", k -> new java.util.ArrayList<>()).add(ge.getDefaultMessage()));
        return validation(errors, req);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Object> handleMethodValidation(HandlerMethodValidationException ex, HttpServletRequest req) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        ex.getParameterValidationResults().forEach(r -> {
            String name = r.getMethodParameter().getParameterName();
            r.getResolvableErrors().forEach(e ->
                    errors.computeIfAbsent(name == null ? "request" : name, k -> new java.util.ArrayList<>())
                            .add(e.getDefaultMessage()));
        });
        return validation(errors, req);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Object> handleConstraint(ConstraintViolationException ex, HttpServletRequest req) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v -> {
            String path = v.getPropertyPath().toString();
            String field = path.contains(".") ? path.substring(path.lastIndexOf('.') + 1) : path;
            errors.computeIfAbsent(field, k -> new java.util.ArrayList<>()).add(v.getMessage());
        });
        return validation(errors, req);
    }

    private ResponseEntity<Object> validation(Map<String, List<String>> errors, HttpServletRequest req) {
        return Problems.response(422, "VALIDATION_FAILED", "Помилка перевірки даних",
                "Одне або декілька полів не пройшли перевірку.", req, errors, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Object> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return Problems.response(400, "MALFORMED_REQUEST", "Некоректний запит",
                "Тіло запиту має неправильний формат JSON або некоректні типи значень.", req, null, null);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class})
    public ResponseEntity<Object> handleBadParam(Exception ex, HttpServletRequest req) {
        String detail = "Некоректний або відсутній параметр запиту.";
        if (ex instanceof MethodArgumentTypeMismatchException m) {
            detail = "Некоректне значення параметра '" + m.getName() + "'.";
        } else if (ex instanceof MissingServletRequestParameterException m) {
            detail = "Відсутній обов’язковий параметр '" + m.getParameterName() + "'.";
        } else if (ex instanceof MissingRequestHeaderException m) {
            detail = "Відсутній обов’язковий заголовок '" + m.getHeaderName() + "'.";
        }
        return Problems.response(400, "BAD_REQUEST", "Некоректний запит", detail, req, null, null);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimistic(ObjectOptimisticLockingFailureException ex, HttpServletRequest req) {
        return Problems.response(409, "VERSION_CONFLICT", "Конфлікт версій",
                "Ресурс було змінено іншим запитом. Оновіть дані та повторіть зміну.", req, null, null);
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<Object> handlePessimistic(PessimisticLockingFailureException ex, HttpServletRequest req) {
        return Problems.response(503, "LOCK_TIMEOUT", "Сервіс тимчасово зайнятий",
                "Не вдалося отримати блокування ресурсу. Повторіть запит.", req, null, 2);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleIntegrity(DataIntegrityViolationException ex, HttpServletRequest req) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return Problems.response(409, "RESOURCE_CONFLICT", "Конфлікт",
                "Запит конфліктує з поточним станом ресурсу.", req, null, null);
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<Object> handleAccessDenied(Exception ex, HttpServletRequest req) {
        return Problems.response(403, "RESOURCE_ACCESS_DENIED", "Доступ заборонено",
                "Недостатньо прав для операції.", req, null, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Object> handleNoResource(NoResourceFoundException ex, HttpServletRequest req) {
        return Problems.response(404, "RESOURCE_NOT_FOUND", "Ресурс не знайдено",
                "Запитаний ресурс не знайдено.", req, null, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> handleMethod(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return Problems.response(405, "METHOD_NOT_ALLOWED", "Метод не підтримується",
                "HTTP-метод " + ex.getMethod() + " не підтримується для цього ресурсу.", req, null, null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Object> handleMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest req) {
        return Problems.response(415, "UNSUPPORTED_MEDIA_TYPE", "Непідтримуваний тип вмісту",
                "Очікується Content-Type: application/json.", req, null, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleAny(Exception ex, HttpServletRequest req) {
        log.error("Unhandled error [{}] on {} {}", Problems.currentTraceId(), req.getMethod(), req.getRequestURI(), ex);
        return Problems.response(500, "INTERNAL_ERROR", "Внутрішня помилка сервера",
                "Сталася непередбачена помилка. Повідомте traceId службі підтримки.", req, null, null);
    }
}
