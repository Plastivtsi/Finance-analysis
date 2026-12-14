package com.spendwise.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    long countByStatus(String status);

    @Query("select count(u) from User u where u.status = 'ACTIVE' and u.emailVerified = true")
    long countVerifiedActive();
}
