package com.everythingcrms.repository;

import com.everythingcrms.entity.Lead;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

// Spring Data JPA writes the SQL for these methods from the method names.
// Example: existsByEmail(email) -> select count(*) > 0 from leads where email = ?
public interface LeadRepository extends JpaRepository<Lead, String> {

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    // Used on update: "is this email used by a DIFFERENT lead?"
    boolean existsByEmailAndIdNot(String email, String id);

    boolean existsByPhoneAndIdNot(String phone, String id);

    Optional<Lead> findByEmail(String email);

    List<Lead> findByStatus(String status);

    List<Lead> findByNameContainingIgnoreCase(String keyword);

    long countByStatus(String status);

    // Derived delete: loads the matching leads, deletes them one by one,
    // and returns how many were deleted. Needs a transaction (see LeadService).
    long deleteByStatus(String status);
}
