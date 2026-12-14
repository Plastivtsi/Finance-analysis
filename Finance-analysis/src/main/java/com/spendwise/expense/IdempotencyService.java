package com.spendwise.expense;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.spendwise.common.ApiException;
import com.spendwise.common.Tokens;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * CF-01: Idempotent Request. Ключ резервується INSERT … ON CONFLICT DO NOTHING у тій самій транзакції,
 * що створює ресурс; результат (статус і тіло) зберігається атомарно разом із ресурсом.
 * Повтор із тим самим ключем і тілом повертає збережену відповідь; з іншим тілом — 409 IDEMPOTENCY_KEY_REUSED.
 */
@Service
public class IdempotencyService {

    public static final Duration TTL = Duration.ofHours(24);

    /** Результат: або новий, або відтворений зі сховища (replayed). */
    public record Result(int status, String body, boolean replayed) {}

    private final EntityManager em;
    private final ObjectMapper canonicalMapper;
    private final ObjectMapper mapper;

    public IdempotencyService(EntityManager em, ObjectMapper mapper) {
        this.em = em;
        this.mapper = mapper;
        this.canonicalMapper = mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                .configure(com.fasterxml.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true);
    }

    public String hash(Object request) {
        try {
            return Tokens.sha256(canonicalMapper.writeValueAsString(request));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Result execute(UUID userId, String operation, String key, Object request, int successStatus,
                          Supplier<Object> action) {
        if (key.length() > 100 || key.isBlank()) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key має містити від 1 до 100 символів.");
        }
        String requestHash = hash(request);
        Instant now = Instant.now();
        UUID rowId = UUID.randomUUID();
        int inserted = em.createNativeQuery("INSERT INTO idempotency_keys "
                        + "(id, user_id, operation, idem_key, request_hash, created_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                .setParameter(1, rowId)
                .setParameter(2, userId)
                .setParameter(3, operation)
                .setParameter(4, key)
                .setParameter(5, requestHash)
                .setParameter(6, java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .setParameter(7, java.time.OffsetDateTime.ofInstant(now.plus(TTL), java.time.ZoneOffset.UTC))
                .executeUpdate();

        if (inserted == 0) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("SELECT request_hash, response_status, response_body, expires_at "
                            + "FROM idempotency_keys WHERE user_id = ? AND operation = ? AND idem_key = ?")
                    .setParameter(1, userId)
                    .setParameter(2, operation)
                    .setParameter(3, key)
                    .getResultList();
            if (rows.isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_PROGRESS", "Конфлікт",
                        "Запит з цим Idempotency-Key ще обробляється. Повторіть пізніше.", null, 1);
            }
            Object[] row = rows.get(0);
            if (!requestHash.equals(row[0])) {
                throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED",
                        "Idempotency-Key уже використано для іншого запиту. Згенеруйте новий ключ.");
            }
            if (row[1] == null) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_PROGRESS", "Конфлікт",
                        "Запит з цим Idempotency-Key ще обробляється. Повторіть пізніше.", null, 1);
            }
            return new Result(((Number) row[1]).intValue(), String.valueOf(row[2]), true);
        }

        Object response = action.get();
        String body;
        try {
            body = mapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        em.createNativeQuery("UPDATE idempotency_keys SET response_status = ?, response_body = ? WHERE id = ?")
                .setParameter(1, successStatus)
                .setParameter(2, body)
                .setParameter(3, rowId)
                .executeUpdate();
        return new Result(successStatus, body, false);
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    @Transactional
    public void purgeExpired() {
        em.createNativeQuery("DELETE FROM idempotency_keys WHERE expires_at < ?")
                .setParameter(1, java.time.OffsetDateTime.ofInstant(Instant.now(), java.time.ZoneOffset.UTC))
                .executeUpdate();
    }
}
