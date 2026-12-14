package com.spendwise.category;

import com.spendwise.category.CategoryService.CategoryDto;
import com.spendwise.category.CategoryService.CategoryRequest;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/categories")
@Tag(name = "Categories", description = "Стандартні та користувацькі категорії (FR-07)")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Список доступних категорій (стандартні + власні)")
    public List<CategoryDto> list() {
        return service.list(CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Створити власну категорію")
    public CategoryDto create(@Valid @RequestBody CategoryRequest req) {
        return service.create(CurrentUser.id(), req);
    }

    @PutMapping("/{categoryId}")
    @Operation(summary = "Оновити власну категорію")
    public CategoryDto update(@PathVariable UUID categoryId, @Valid @RequestBody CategoryRequest req) {
        return service.update(CurrentUser.id(), categoryId, req);
    }

    @DeleteMapping("/{categoryId}")
    @Operation(summary = "Видалити власну категорію",
            description = "Якщо категорія використовується — передайте reassignTo=<id категорії> або reassignTo=none.")
    public ResponseEntity<Void> delete(@PathVariable UUID categoryId,
                                       @RequestParam(required = false) String reassignTo) {
        service.delete(CurrentUser.id(), categoryId, reassignTo);
        return ResponseEntity.noContent().build();
    }
}
