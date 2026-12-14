package com.spendwise.category;

import com.spendwise.common.ApiException;
import com.spendwise.expense.ExpenseRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** FR-07: стандартні та користувацькі категорії. */
@Service
public class CategoryService {

    public record CategoryDto(UUID id, String name, String color, String icon, boolean system, String systemKey,
                              long usageCount) {
        public static CategoryDto of(Category c, long usage) {
            return new CategoryDto(c.getId(), c.getName(), c.getColor(), c.getIcon(), c.isSystem(), c.getSystemKey(), usage);
        }
    }

    public record CategoryRequest(
            @NotBlank(message = "Вкажіть назву") @Size(min = 1, max = 80, message = "Назва має містити від 1 до 80 символів")
            String name,
            @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Колір у форматі #RRGGBB") String color,
            @Size(max = 40) @Pattern(regexp = "^[a-z0-9-]*$", message = "Некоректна назва іконки") String icon) {}

    /** Компактне представлення категорії у відповідях інших ресурсів. */
    public record CategoryRef(UUID id, String name, String color, String icon) {
        public static CategoryRef of(Category c) {
            return c == null ? null : new CategoryRef(c.getId(), c.getName(), c.getColor(), c.getIcon());
        }
    }

    private final CategoryRepository categories;
    private final ExpenseRepository expenses;

    public CategoryService(CategoryRepository categories, ExpenseRepository expenses) {
        this.categories = categories;
        this.expenses = expenses;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> list(UUID userId) {
        Map<UUID, Long> usage = new HashMap<>();
        for (Object[] row : expenses.usageByCategory(userId)) {
            usage.put((UUID) row[0], (Long) row[1]);
        }
        return categories.findVisible(userId).stream()
                .map(c -> CategoryDto.of(c, usage.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<UUID, Category> visibleMap(UUID userId) {
        Map<UUID, Category> map = new HashMap<>();
        categories.findVisible(userId).forEach(c -> map.put(c.getId(), c));
        return map;
    }

    /** Перевіряє, що категорія існує і доступна користувачу (системна або власна). */
    public Category requireVisible(UUID categoryId, UUID userId) {
        return categories.findVisible(categoryId, userId)
                .orElseThrow(() -> ApiException.notFound("Категорію не знайдено."));
    }

    @Transactional
    public CategoryDto create(UUID userId, CategoryRequest req) {
        ensureNameFree(userId, req.name(), null);
        Category c = new Category();
        c.setOwnerId(userId);
        c.setName(req.name());
        c.setColor(req.color() == null ? "#6366F1" : req.color().toUpperCase());
        c.setIcon(req.icon() == null || req.icon().isBlank() ? "tag" : req.icon());
        categories.save(c);
        return CategoryDto.of(c, 0);
    }

    @Transactional
    public CategoryDto update(UUID userId, UUID id, CategoryRequest req) {
        Category c = requireVisible(id, userId);
        if (c.isSystem()) {
            throw ApiException.forbidden("SYSTEM_CATEGORY_READ_ONLY", "Стандартні категорії не можна змінювати.");
        }
        ensureNameFree(userId, req.name(), id);
        c.setName(req.name());
        if (req.color() != null) c.setColor(req.color().toUpperCase());
        if (req.icon() != null && !req.icon().isBlank()) c.setIcon(req.icon());
        return CategoryDto.of(c, expenses.countByCategory(id));
    }

    /**
     * Видалення власної категорії. Якщо категорія використовується, потрібно вказати reassignTo
     * (або явно дозволити зняти категорію з витрат: reassignTo = "none").
     */
    @Transactional
    public void delete(UUID userId, UUID id, String reassignTo) {
        Category c = requireVisible(id, userId);
        if (c.isSystem()) {
            throw ApiException.forbidden("SYSTEM_CATEGORY_READ_ONLY", "Стандартні категорії не можна видаляти.");
        }
        long used = expenses.countByCategory(id);
        if (used > 0) {
            if (reassignTo == null || reassignTo.isBlank()) {
                throw ApiException.conflict("CATEGORY_IN_USE",
                        "Категорія використовується у " + used + " витратах. Оберіть категорію для перенесення.");
            }
            if ("none".equalsIgnoreCase(reassignTo)) {
                expenses.clearCategory(id);
            } else {
                UUID target;
                try {
                    target = UUID.fromString(reassignTo);
                } catch (IllegalArgumentException e) {
                    throw ApiException.fieldError("reassignTo", "Некоректний ідентифікатор категорії.");
                }
                if (target.equals(id)) {
                    throw ApiException.fieldError("reassignTo", "Неможливо перенести витрати в ту саму категорію.");
                }
                requireVisible(target, userId);
                expenses.reassignCategory(id, target);
            }
        }
        categories.delete(c);
    }

    private void ensureNameFree(UUID userId, String name, UUID excludeId) {
        boolean taken = categories.findIdsByVisibleName(userId, Category.normalize(name)).stream()
                .anyMatch(existing -> !existing.equals(excludeId));
        if (taken) {
            throw ApiException.conflict("CATEGORY_ALREADY_EXISTS", "Категорія з такою назвою вже існує.");
        }
    }
}
