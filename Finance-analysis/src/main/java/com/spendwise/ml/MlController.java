package com.spendwise.ml;

import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@Tag(name = "ML", description = "Пропозиція категорії та статус фонової класифікації (FR-06, CF-05)")
public class MlController {

    public record PredictRequest(@NotBlank(message = "Вкажіть опис") @Size(max = 500) String description) {}

    public record PredictResponse(SuggestionService.Suggestion suggestion) {}

    public record ModelSummary(boolean ready, String version, String algorithm, Double macroF1, Integer testSize) {}

    private final SuggestionService suggestions;
    private final ClassificationJobService jobs;
    private final ExpenseClassifier classifier;

    public MlController(SuggestionService suggestions, ClassificationJobService jobs, ExpenseClassifier classifier) {
        this.suggestions = suggestions;
        this.jobs = jobs;
        this.classifier = classifier;
    }

    @PostMapping("/api/ml/predict")
    @Operation(summary = "Запропонувати категорію за описом (з власної історії або ML)")
    public PredictResponse predict(@Valid @RequestBody PredictRequest req) {
        return new PredictResponse(suggestions.suggest(CurrentUser.id(), req.description()).orElse(null));
    }

    @GetMapping("/api/ml/info")
    @SecurityRequirements
    @Operation(summary = "Коротка інформація про поточну модель")
    public ModelSummary info() {
        ExpenseClassifier.ModelInfo i = classifier.info();
        if (i == null) return new ModelSummary(false, null, null, null, null);
        return new ModelSummary(true, i.version(), i.algorithm(), i.syntheticTest().macroF1(), i.syntheticTest().size());
    }

    @GetMapping("/api/classification-jobs/{jobId}")
    @Operation(summary = "Статус задачі класифікації (лише власник)")
    public ClassificationJobService.JobDto job(@PathVariable UUID jobId) {
        return jobs.get(jobId, CurrentUser.id());
    }
}
