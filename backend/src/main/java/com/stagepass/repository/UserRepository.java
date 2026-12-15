package com.stagepass.repository;

import com.stagepass.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<AppUser, UUID> {

    /** Emails are always stored lower-cased, so callers must pass a lower-cased value. */
    Optional<AppUser> findByEmail(String email);

    boolean existsByEmail(String email);
}
