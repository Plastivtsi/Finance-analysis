package com.spendwise.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Формування тіла помилки у форматі RFC 7807 (application/problem+json) з полями
 * type, title, status, code, detail, instance, traceId, errors, retryAfterSeconds.
 */
public final class Problems {

    public static final String MEDIA_TYPE = "application/problem+json";
    public static final String TYPE_BASE = "https://api.spendwise.local/errors/";

    private Problems() {}

    public static String currentTraceId() {
        String id = MDC.get(TraceIdFilter.MDC_KEY);
        return id != null ? id : "trace-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public static Map<String, Object> body(int status, String code, String title, String detail, String instance,
                                           Map<String, List<String>> errors, Integer retryAfterSeconds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", TYPE_BASE + code.toLowerCase(Locale.ROOT).replace('_', '-'));
        body.put("title", title);
        body.put("status", status);
        body.put("code", code);
        body.put("detail", detail);
        body.put("instance", instance);
        body.put("traceId", currentTraceId());
        if (errors != null && !errors.isEmpty()) {
            body.put("errors", errors);
        }
        if (retryAfterSeconds != null) {
            body.put("retryAfterSeconds", retryAfterSeconds);
        }
        return body;
    }

    public static ResponseEntity<Object> response(int status, String code, String title, String detail,
                                                  HttpServletRequest request, Map<String, List<String>> errors,
                                                  Integer retryAfterSeconds) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .header(HttpHeaders.CONTENT_TYPE, MEDIA_TYPE);
        if (retryAfterSeconds != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        }
        if (status == 401) {
            builder.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return builder.body(body(status, code, title, detail, request.getRequestURI(), errors, retryAfterSeconds));
    }

    /** Запис помилки напряму в servlet-відповідь (для фільтрів безпеки та rate limiting). */
    public static void write(HttpServletResponse response, ObjectMapper mapper, int status, String code,
                             String title, String detail, String instance, Integer retryAfterSeconds) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MEDIA_TYPE + ";charset=UTF-8");
        if (retryAfterSeconds != null) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        }
        if (status == 401) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        mapper.writeValue(response.getOutputStream(),
                body(status, code, title, detail, instance, null, retryAfterSeconds));
    }
}
