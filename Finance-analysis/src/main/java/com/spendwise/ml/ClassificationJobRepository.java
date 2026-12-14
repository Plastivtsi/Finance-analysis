package com.spendwise.ml;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClassificationJobRepository extends JpaRepository<ClassificationJob, UUID> {

    Optional<ClassificationJob> findByExpenseIdAndSourceVersionAndModelVersion(UUID expenseId, long sourceVersion,
                                                                               String modelVersion);

    @Query("select j.status, count(j) from ClassificationJob j group by j.status")
    List<Object[]> countByStatus();

    @Query("select j from ClassificationJob j where j.id = :id and j.ownerId = :ownerId")
    Optional<ClassificationJob> findOwned(@Param("id") UUID id, @Param("ownerId") UUID ownerId);
}
