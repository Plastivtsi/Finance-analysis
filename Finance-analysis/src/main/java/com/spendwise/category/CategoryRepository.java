package com.spendwise.category;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    @Query("select c from Category c where c.ownerId is null or c.ownerId = :userId "
            + "order by case when c.ownerId is null then 0 else 1 end, c.name")
    List<Category> findVisible(@Param("userId") UUID userId);

    @Query("select c from Category c where c.id = :id and (c.ownerId is null or c.ownerId = :userId)")
    Optional<Category> findVisible(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("select c.id from Category c where (c.ownerId is null or c.ownerId = :userId) and c.nameNormalized = :name")
    List<UUID> findIdsByVisibleName(@Param("userId") UUID userId, @Param("name") String name);

    Optional<Category> findBySystemKey(String systemKey);

    List<Category> findBySystemKeyIsNotNull();
}
