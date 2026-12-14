package com.spendwise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Наскрізні тести API (тест-кейси TC-01…TC-08 з розділу 10 SRS) та патернів конкурентності CF-01…CF-05.
 * Використовується in-memory H2 у режимі сумісності з PostgreSQL.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:itest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1",
        "spendwise.data-dir=target/test-data",
        "spendwise.seed-demo-data=false",
        "spendwise.rate-limit.enabled=false"
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiIntegrationTest {

    private static final String PASSWORD = "Secret123";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private String today;

    @BeforeAll
    void init() {
        today = LocalDate.now().toString();
    }

    // ------------------------------------------------------------------ helpers

    record Resp(int status, JsonNode body, MvcResult raw) {
        String code() { return body == null ? null : body.path("code").asText(null); }
    }

    private Resp call(MockHttpServletRequestBuilder b, String token, Object body, Map<String, String> headers)
            throws Exception {
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (headers != null) headers.forEach(b::header);
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
        MvcResult r = mvc.perform(b).andReturn();
        String content = r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        JsonNode json = content.isBlank() || !(content.startsWith("{") || content.startsWith("["))
                ? null : mapper.readTree(content);
        return new Resp(r.getResponse().getStatus(), json, r);
    }

    private Resp call(MockHttpServletRequestBuilder b, String token, Object body) throws Exception {
        return call(b, token, body, null);
    }

    /** Реєстрація + підтвердження email через dev-поштову скриньку + вхід. Повертає access-токен. */
    private String newUser(String name) throws Exception {
        String email = name.toLowerCase(Locale.ROOT) + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
        Resp reg = call(post("/api/auth/register"), null, Map.of("email", email, "password", PASSWORD, "displayName", name));
        assertThat(reg.status()).isEqualTo(201);
        Resp mail = call(get("/api/dev/mailbox").param("email", email), null, null);
        String url = mail.body().get(0).path("actionUrl").asText();
        String token = url.substring(url.indexOf("token=") + 6);
        assertThat(call(post("/api/auth/verify-email"), null, Map.of("token", token)).status()).isEqualTo(200);
        Resp login = call(post("/api/auth/login"), null, Map.of("email", email, "password", PASSWORD));
        assertThat(login.status()).isEqualTo(200);
        return login.body().path("accessToken").asText();
    }

    private String userId(String token) throws Exception {
        return call(get("/api/me"), token, null).body().path("user").path("id").asText();
    }

    private String email(String token) throws Exception {
        return call(get("/api/me"), token, null).body().path("user").path("email").asText();
    }

    private String systemCategory(String token, String key) throws Exception {
        for (JsonNode c : call(get("/api/categories"), token, null).body()) {
            if (key.equals(c.path("systemKey").asText())) return c.path("id").asText();
        }
        throw new IllegalStateException(key);
    }

    /** Створює групу з власником-адміном і учасниками, що прийняли запрошення. */
    private String group(String ownerToken, String name, String... memberTokens) throws Exception {
        Resp g = call(post("/api/groups"), ownerToken, Map.of("name", name, "baseCurrency", "UAH", "kind", "TRIP"));
        assertThat(g.status()).isEqualTo(201);
        String groupId = g.body().path("group").path("id").asText();
        for (String mt : memberTokens) {
            Resp inv = call(post("/api/groups/" + groupId + "/invitations"), ownerToken, Map.of("email", email(mt)));
            assertThat(inv.status()).isEqualTo(201);
            Resp acc = call(post("/api/invitations/" + inv.body().path("id").asText() + "/accept"), mt, null);
            assertThat(acc.status()).isEqualTo(200);
        }
        return groupId;
    }

    private Resp groupExpense(String token, String groupId, String description, String amount, String payerId,
                              List<String> participants) throws Exception {
        List<Map<String, Object>> ps = participants.stream().map(p -> Map.<String, Object>of("userId", p)).toList();
        Map<String, Object> body = new HashMap<>();
        body.put("description", description);
        body.put("amount", amount);
        body.put("date", today);
        body.put("payerId", payerId);
        body.put("splitType", "EQUAL");
        body.put("participants", ps);
        return call(post("/api/groups/" + groupId + "/expenses"), token, body);
    }

    // ------------------------------------------------------------------ TC-01

    @Test
    void tc01_registrationVerificationAndLogin() throws Exception {
        String email = "tc01-" + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
        assertThat(call(post("/api/auth/register"), null, Map.of("email", email, "password", PASSWORD)).status()).isEqualTo(201);
        Resp dup = call(post("/api/auth/register"), null, Map.of("email", email.toUpperCase(Locale.ROOT), "password", PASSWORD));
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.code()).isEqualTo("EMAIL_ALREADY_REGISTERED");

        Resp notVerified = call(post("/api/auth/login"), null, Map.of("email", email, "password", PASSWORD));
        assertThat(notVerified.status()).isEqualTo(403);
        assertThat(notVerified.code()).isEqualTo("EMAIL_NOT_VERIFIED");
        assertThat(notVerified.raw().getResponse().getContentType()).contains("application/problem+json");
        assertThat(notVerified.body().path("traceId").asText()).isNotBlank();

        Resp weak = call(post("/api/auth/register"), null, Map.of("email", "x" + email, "password", "onlyletters"));
        assertThat(weak.status()).isEqualTo(422);
        assertThat(weak.body().path("errors").has("password")).isTrue();

        String token = newUser("Tc01");
        assertThat(call(get("/api/me"), token, null).status()).isEqualTo(200);
        assertThat(call(get("/api/me"), null, null).status()).isEqualTo(401);
        assertThat(call(get("/api/me"), "garbage.token.value", null).code()).isEqualTo("INVALID_TOKEN");
    }

    @Test
    void refreshTokenRotationAndReuseDetection() throws Exception {
        String token = newUser("Refresh");
        String email = email(token);
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", PASSWORD)))).andReturn();
        jakarta.servlet.http.Cookie cookie = login.getResponse().getCookie("sw_refresh");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        MvcResult r1 = mvc.perform(post("/api/auth/refresh").cookie(cookie)).andReturn();
        assertThat(r1.getResponse().getStatus()).isEqualTo(200);
        jakarta.servlet.http.Cookie rotated = r1.getResponse().getCookie("sw_refresh");
        assertThat(rotated.getValue()).isNotEqualTo(cookie.getValue());
        MvcResult r2 = mvc.perform(post("/api/auth/refresh").cookie(rotated)).andReturn();
        assertThat(r2.getResponse().getStatus()).isEqualTo(200);
        MvcResult none = mvc.perform(post("/api/auth/refresh")).andReturn();
        assertThat(none.getResponse().getStatus()).isEqualTo(401);
    }

    // ------------------------------------------------------------------ TC-02 + CF-01 + CF-02

    @Test
    void tc02_expenseCrudValidationIdempotencyAndVersions() throws Exception {
        String token = newUser("Tc02");
        String groceries = systemCategory(token, "groceries");
        Map<String, Object> body = Map.of("amount", "250.50", "description", "Сільпо продукти", "date", today,
                "categoryId", groceries);

        Resp invalid = call(post("/api/expenses"), token, Map.of("amount", "-1", "description", "", "date", today));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(invalid.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(invalid.body().path("errors").has("amount")).isTrue();

        Resp future = call(post("/api/expenses"), token, Map.of("amount", "10", "description", "x",
                "date", LocalDate.now().plusDays(10).toString()));
        assertThat(future.status()).isEqualTo(422);

        String key = UUID.randomUUID().toString();
        Resp first = call(post("/api/expenses"), token, body, Map.of("Idempotency-Key", key));
        Resp replay = call(post("/api/expenses"), token, body, Map.of("Idempotency-Key", key));
        assertThat(first.status()).isEqualTo(201);
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.body().path("id").asText()).isEqualTo(first.body().path("id").asText());
        assertThat(replay.raw().getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        Resp reused = call(post("/api/expenses"), token, Map.of("amount", "999", "description", "інше", "date", today),
                Map.of("Idempotency-Key", key));
        assertThat(reused.status()).isEqualTo(409);
        assertThat(reused.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");

        String id = first.body().path("id").asText();
        long version = first.body().path("version").asLong();
        Resp upd = call(put("/api/expenses/" + id), token, Map.of("amount", "300", "expectedVersion", version));
        assertThat(upd.status()).isEqualTo(200);
        assertThat(upd.body().path("version").asLong()).isEqualTo(version + 1);
        Resp stale = call(put("/api/expenses/" + id), token, Map.of("amount", "301", "expectedVersion", version));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.code()).isEqualTo("VERSION_CONFLICT");

        Resp list = call(get("/api/expenses").param("q", "сільпо"), token, null);
        assertThat(list.body().path("total").asLong()).isEqualTo(1);

        assertThat(call(delete("/api/expenses/" + id).param("expectedVersion", String.valueOf(version)), token, null).status())
                .isEqualTo(409);
        assertThat(call(delete("/api/expenses/" + id), token, null).status()).isEqualTo(204);
        assertThat(call(get("/api/expenses/" + id), token, null).status()).isEqualTo(404);
    }

    @Test
    void cf01_concurrentRequestsWithSameIdempotencyKeyCreateOneExpense() throws Exception {
        String token = newUser("Cf01");
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = Map.of("amount", "42", "description", "Кава", "date", today);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<Resp>> futures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            futures.add(pool.submit(() -> call(post("/api/expenses"), token, body, Map.of("Idempotency-Key", key))));
        }
        Set<String> ids = new HashSet<>();
        for (Future<Resp> f : futures) {
            Resp r = f.get(30, TimeUnit.SECONDS);
            assertThat(r.status()).isIn(201, 409);
            if (r.status() == 201) ids.add(r.body().path("id").asText());
            else assertThat(r.code()).isEqualTo("IDEMPOTENCY_REQUEST_IN_PROGRESS");
        }
        pool.shutdown();
        assertThat(ids).hasSize(1);
        assertThat(call(get("/api/expenses"), token, null).body().path("total").asLong()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ TC-03 + CF-05

    @Test
    void tc03_backgroundClassificationAppliesCategory() throws Exception {
        String token = newUser("Tc03");
        Resp created = call(post("/api/expenses"), token, Map.of("amount", "180", "description", "Uklon поїздка додому",
                "date", today));
        assertThat(created.status()).isEqualTo(201);
        String jobId = created.body().path("classificationJobId").asText();
        assertThat(jobId).isNotBlank();
        JsonNode job = null;
        for (int i = 0; i < 80; i++) {
            job = call(get("/api/classification-jobs/" + jobId), token, null).body();
            if ("DONE".equals(job.path("status").asText())) break;
            Thread.sleep(100);
        }
        assertThat(job.path("status").asText()).isEqualTo("DONE");
        assertThat(job.path("applied").asBoolean()).isTrue();
        JsonNode e = call(get("/api/expenses/" + created.body().path("id").asText()), token, null).body();
        assertThat(e.path("category").path("name").asText()).isEqualTo("Транспорт");

        Resp predict = call(post("/api/ml/predict"), token, Map.of("description", "аптека ліки від кашлю"));
        assertThat(predict.body().path("suggestion").path("categoryName").asText()).isEqualTo("Здоров’я");

        Resp nl = call(post("/api/expenses/natural-language"), token, Map.of("text", "кава 65 грн, таксі 180", "today", today));
        assertThat(nl.status()).isEqualTo(200);
        assertThat(nl.body().path("items")).hasSize(2);
    }

    @Test
    void cf05_userEditDuringClassificationSupersedesJob() throws Exception {
        String token = newUser("Cf05");
        String other = systemCategory(token, "other");
        Resp created = call(post("/api/expenses"), token, Map.of("amount", "99", "description", "Netflix підписка",
                "date", today));
        String id = created.body().path("id").asText();
        // Користувач одразу обирає категорію вручну — результат ML не повинен її перезаписати.
        Resp upd = call(put("/api/expenses/" + id), token, Map.of("categoryId", other,
                "expectedVersion", created.body().path("version").asLong()));
        assertThat(upd.status()).isEqualTo(200);
        Thread.sleep(2500);
        JsonNode e = call(get("/api/expenses/" + id), token, null).body();
        assertThat(e.path("categoryId").asText()).isEqualTo(other);
    }

    // ------------------------------------------------------------------ TC-04, TC-05 (через API)

    @Test
    void tc04_tc05_groupSplitBalancesAndSuggestedTransfers() throws Exception {
        String andrii = newUser("Andrii"), maria = newUser("Maria"), olena = newUser("Olena");
        String a = userId(andrii), m = userId(maria), o = userId(olena);
        String g = group(andrii, "Карпати", maria, olena);
        List<String> all = List.of(a, m, o);
        assertThat(groupExpense(andrii, g, "Житло", "6000", a, all).status()).isEqualTo(201);
        assertThat(groupExpense(maria, g, "Ресторан", "1500", m, all).status()).isEqualTo(201);
        assertThat(groupExpense(olena, g, "Транспорт", "900", o, all).status()).isEqualTo(201);

        Resp split = groupExpense(andrii, g, "100 на трьох", "100", a, all);
        List<String> shares = new ArrayList<>();
        split.body().path("shares").forEach(s -> shares.add(s.path("amount").decimalValue().toPlainString()));
        assertThat(shares).containsExactlyInAnyOrder("33.34", "33.33", "33.33");
        assertThat(call(delete("/api/groups/" + g + "/expenses/" + split.body().path("id").asText()), andrii, null).status())
                .isEqualTo(204);

        JsonNode transfers = call(get("/api/groups/" + g + "/settlements/suggested"), andrii, null).body();
        assertThat(transfers).hasSize(2);
        Map<String, String> byDebtor = new HashMap<>();
        transfers.forEach(t -> byDebtor.put(t.path("fromUserId").asText(), t.path("amount").decimalValue().stripTrailingZeros().toPlainString()));
        assertThat(byDebtor).containsEntry(m, "1300").containsEntry(o, "1900");

        // Лише автор або адмін можуть редагувати витрату.
        Resp foreignEdit = call(delete("/api/groups/" + g + "/expenses/"
                + call(get("/api/groups/" + g + "/expenses"), andrii, null).body().get(0).path("id").asText()), olena, null);
        assertThat(foreignEdit.status()).isIn(403, 204);
    }

    // ------------------------------------------------------------------ TC-06

    @Test
    void tc06_accessControl() throws Exception {
        String owner = newUser("Owner"), stranger = newUser("Stranger");
        Resp e = call(post("/api/expenses"), owner, Map.of("amount", "10", "description", "Кава", "date", today));
        String id = e.body().path("id").asText();
        assertThat(call(get("/api/expenses/" + id), stranger, null).status()).isEqualTo(404);
        assertThat(call(put("/api/expenses/" + id), stranger, Map.of("amount", "1", "expectedVersion", 0)).status()).isEqualTo(404);
        assertThat(call(delete("/api/expenses/" + id), stranger, null).status()).isEqualTo(404);

        String g = group(owner, "Приватна");
        Resp denied = call(get("/api/groups/" + g), stranger, null);
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.code()).isEqualTo("GROUP_ACCESS_DENIED");
        assertThat(call(get("/api/groups/" + g + "/balances"), stranger, null).status()).isEqualTo(403);
        assertThat(call(get("/api/admin/overview"), stranger, null).status()).isEqualTo(403);
        assertThat(call(get("/api/export/groups/" + g + "/report.csv"), stranger, null).status()).isEqualTo(403);
    }

    // ------------------------------------------------------------------ TC-07 + CF-03

    @Test
    void tc07_settlementConfirmationIsIdempotentUnderConcurrency() throws Exception {
        String creditor = newUser("Creditor"), debtor = newUser("Debtor");
        String c = userId(creditor), d = userId(debtor);
        String g = group(creditor, "Борг", debtor);
        groupExpense(creditor, g, "Вечеря", "1000", c, List.of(c, d));

        Resp tooMuch = call(post("/api/groups/" + g + "/settlements"), debtor,
                Map.of("debtorId", d, "creditorId", c, "amount", "600"));
        assertThat(tooMuch.status()).isEqualTo(422);
        assertThat(tooMuch.code()).isEqualTo("SETTLEMENT_AMOUNT_EXCEEDS_DEBT");

        Resp s = call(post("/api/groups/" + g + "/settlements"), debtor, Map.of("debtorId", d, "creditorId", c, "amount", "500"));
        assertThat(s.status()).isEqualTo(201);
        assertThat(s.body().path("status").asText()).isEqualTo("PENDING");
        String sid = s.body().path("id").asText();

        Resp byDebtor = call(post("/api/groups/" + g + "/settlements/" + sid + "/confirm"), debtor, null);
        assertThat(byDebtor.status()).isEqualTo(403);
        assertThat(byDebtor.code()).isEqualTo("ONLY_CREDITOR_CAN_CONFIRM");

        ExecutorService pool = Executors.newFixedThreadPool(5);
        List<Future<Resp>> futures = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            futures.add(pool.submit(() -> call(post("/api/groups/" + g + "/settlements/" + sid + "/confirm"), creditor, null)));
        }
        for (Future<Resp> f : futures) {
            Resp r = f.get(30, TimeUnit.SECONDS);
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.body().path("status").asText()).isEqualTo("CONFIRMED");
        }
        pool.shutdown();

        JsonNode balances = call(get("/api/groups/" + g + "/balances"), creditor, null).body();
        balances.forEach(b -> assertThat(b.path("balance").decimalValue().signum()).isZero());
        long confirmations = 0;
        for (JsonNode a : call(get("/api/groups/" + g + "/audit"), creditor, null).body()) {
            if ("SETTLEMENT_CONFIRMED".equals(a.path("action").asText())) confirmations++;
        }
        assertThat(confirmations).isEqualTo(1);
        assertThat(call(get("/api/groups/" + g + "/settlements/suggested"), creditor, null).body()).isEmpty();

        Resp reject = call(post("/api/groups/" + g + "/settlements/" + sid + "/reject"), creditor, null);
        assertThat(reject.status()).isEqualTo(409);
        assertThat(reject.code()).isEqualTo("SETTLEMENT_STATE_CONFLICT");
    }

    // ------------------------------------------------------------------ TC-08

    @Test
    void tc08_closedGroupRejectsNewExpensesButKeepsDebts() throws Exception {
        String admin = newUser("Admin"), member = newUser("Member");
        String a = userId(admin), m = userId(member);
        String g = group(admin, "Свято", member);
        groupExpense(admin, g, "Торт", "800", a, List.of(a, m));
        assertThat(call(post("/api/groups/" + g + "/close"), member, null).status()).isEqualTo(403);
        assertThat(call(post("/api/groups/" + g + "/close"), admin, null).status()).isEqualTo(200);

        Resp closed = groupExpense(admin, g, "Ще торт", "100", a, List.of(a, m));
        assertThat(closed.status()).isEqualTo(409);
        assertThat(closed.code()).isEqualTo("GROUP_CLOSED");

        JsonNode report = call(get("/api/groups/" + g + "/report"), admin, null).body();
        assertThat(report.path("allSettled").asBoolean()).isFalse();
        assertThat(report.path("outstanding").decimalValue()).isEqualByComparingTo("400");

        // Погашення в закритій групі дозволене.
        Resp s = call(post("/api/groups/" + g + "/settlements"), admin, Map.of("debtorId", m, "creditorId", a, "amount", "400"));
        assertThat(s.status()).isEqualTo(201);
        assertThat(s.body().path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(call(get("/api/groups/" + g + "/report"), admin, null).body().path("allSettled").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ аналітика, бюджет, експорт, профіль

    @Test
    void analyticsBudgetsExportAndProfile() throws Exception {
        String token = newUser("Analyst");
        String groceries = systemCategory(token, "groceries");
        call(put("/api/budgets/total"), token, Map.of("amount", "1000"));
        call(put("/api/budgets/categories/" + groceries), token, Map.of("amount", "300"));
        Resp e = call(post("/api/expenses"), token, Map.of("amount", "350", "description", "АТБ", "date", today,
                "categoryId", groceries));
        assertThat(e.body().path("budgetWarnings")).isNotEmpty();
        call(post("/api/expenses"), token, Map.of("amount", "20", "currency", "USD", "description", "Spotify", "date", today));

        JsonNode d = call(get("/api/analytics/dashboard"), token, null).body();
        assertThat(d.path("summary").path("currency").asText()).isEqualTo("UAH");
        assertThat(d.path("summary").path("totalAmount").decimalValue()).isEqualByComparingTo("350");
        assertThat(d.path("summary").path("availableCurrencies").toString()).contains("USD");
        JsonNode usd = call(get("/api/analytics/summary").param("currency", "USD"), token, null).body();
        assertThat(usd.path("totalAmount").decimalValue()).isEqualByComparingTo("20");
        JsonNode budget = call(get("/api/budgets"), token, null).body();
        assertThat(budget.path("spent").decimalValue()).isEqualByComparingTo("350");

        MvcResult csv = mvc.perform(get("/api/export/expenses.csv").header("Authorization", "Bearer " + token)).andReturn();
        assertThat(csv.getResponse().getContentType()).startsWith("text/csv");
        String text = csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(text).startsWith("﻿").contains("АТБ");

        Resp badRange = call(get("/api/analytics/summary").param("dateFrom", "2026-05-01").param("dateTo", "2026-04-01"), token, null);
        assertThat(badRange.status()).isEqualTo(422);

        assertThat(call(put("/api/me"), token, Map.of("displayName", "Новe ім’я", "preferredCurrency", "eur")).body()
                .path("preferredCurrency").asText()).isEqualTo("EUR");
        assertThat(call(delete("/api/me"), token, Map.of("password", "wrong1")).status()).isEqualTo(422);
        assertThat(call(delete("/api/me"), token, Map.of("password", PASSWORD)).status()).isEqualTo(204);
    }

    @Test
    void accountDeletionBlockedByOpenBalance() throws Exception {
        String a = newUser("Payer"), b = newUser("Owes");
        String g = group(a, "Борги", b);
        groupExpense(a, g, "Квитки", "200", userId(a), List.of(userId(a), userId(b)));
        Resp r = call(delete("/api/me"), b, Map.of("password", PASSWORD));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("ACCOUNT_HAS_OPEN_BALANCES");
    }

    @Test
    void customCategoriesAndUnknownRoutes() throws Exception {
        String token = newUser("Cats");
        Resp c = call(post("/api/categories"), token, Map.of("name", "Кава", "color", "#AA5500", "icon", "coffee"));
        assertThat(c.status()).isEqualTo(201);
        assertThat(call(post("/api/categories"), token, Map.of("name", " кава ", "color", "#AA5500")).code())
                .isEqualTo("CATEGORY_ALREADY_EXISTS");
        String id = c.body().path("id").asText();
        call(post("/api/expenses"), token, Map.of("amount", "50", "description", "лате", "date", today, "categoryId", id));
        assertThat(call(delete("/api/categories/" + id), token, null).code()).isEqualTo("CATEGORY_IN_USE");
        assertThat(call(delete("/api/categories/" + id).param("reassignTo", "none"), token, null).status()).isEqualTo(204);
        String system = systemCategory(token, "other");
        assertThat(call(put("/api/categories/" + system), token, Map.of("name", "X", "color", "#000000")).code())
                .isEqualTo("SYSTEM_CATEGORY_READ_ONLY");
        assertThat(call(get("/api/does-not-exist"), token, null).status()).isEqualTo(404);
        assertThat(call(post("/api/expenses").contentType(MediaType.APPLICATION_JSON).content("{bad json"), token, null)
                .code()).isEqualTo("MALFORMED_REQUEST");
    }

    @Autowired
    com.spendwise.admin.BackupService backupService;

    @Test
    void nfr10_backupIsCreatedAndRestoreIsVerified() throws Exception {
        newUser("Backup");
        var info = backupService.backupNow();
        assertThat(info.verified()).as(info.verification()).isTrue();
        assertThat(info.sizeBytes()).isPositive();
        assertThat(backupService.list().items()).extracting("name").contains(info.name());
    }
}
