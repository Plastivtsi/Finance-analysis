package com.spendwise.admin;

import com.spendwise.ml.ExpenseClassifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@Tag(name = "Health")
public class HealthController {

    private final ExpenseClassifier classifier;
    private final Instant startedAt = Instant.now();

    public HealthController(ExpenseClassifier classifier) {
        this.classifier = classifier;
    }

    @GetMapping("/api/health")
    @Operation(summary = "Перевірка стану сервісу")
    public Map<String, Object> health() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "ok");
        m.put("ml", classifier.isReady() ? "ready" : "unavailable");
        m.put("startedAt", startedAt);
        return m;
    }
}
