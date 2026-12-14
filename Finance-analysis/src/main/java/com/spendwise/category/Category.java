package com.spendwise.category;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** Категорія витрат: системна (owner = null) або користувацька (FR-07). */
@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "name_normalized", nullable = false, length = 80)
    private String nameNormalized;

    @Column(nullable = false, length = 7)
    private String color;

    @Column(nullable = false, length = 40)
    private String icon = "tag";

    @Column(name = "system_key", length = 40)
    private String systemKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Version
    private Long version;

    public static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public boolean isSystem() {
        return ownerId == null;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public void setOwnerId(UUID ownerId) { this.ownerId = ownerId; }
    public String getName() { return name; }
    public void setName(String name) {
        this.name = name.trim().replaceAll("\\s+", " ");
        this.nameNormalized = normalize(name);
    }
    public String getNameNormalized() { return nameNormalized; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }
    public String getSystemKey() { return systemKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Long getVersion() { return version; }
}
