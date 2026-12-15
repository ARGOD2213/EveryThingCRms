package com.everythingcrms.service;

import com.everythingcrms.dto.LeadPageResponse;
import com.everythingcrms.dto.LeadRequest;
import com.everythingcrms.entity.Lead;
import com.everythingcrms.exception.DuplicateLeadException;
import com.everythingcrms.exception.InvalidLeadStatusException;
import com.everythingcrms.exception.LeadNotFoundException;
import com.everythingcrms.repository.LeadRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// @Service tells Spring this class contains business logic.
// Spring creates one LeadService object and injects it into LeadController.
//
// Rules this class enforces:
//  - email and phone must be unique across all leads (409 if not)
//  - status must be NEW, CONTACTED, QUALIFIED or LOST (400 if not)
//  - email is stored in lower case, status in upper case
//
// Errors are thrown as exceptions; GlobalExceptionHandler converts them to HTTP codes.
@Service
public class LeadService {

    public static final List<String> ALLOWED_STATUSES = List.of("NEW", "CONTACTED", "QUALIFIED", "LOST");

    private final LeadRepository leadRepository;

    // Constructor injection: Spring passes the repository in.
    public LeadService(LeadRepository leadRepository) {
        this.leadRepository = leadRepository;
    }

    // ---------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public List<Lead> getAllLeads() {
        return leadRepository.findAll();
    }

    public static final int MAX_PAGE_SIZE = 100;

    // One page of leads, sorted by name then id (id makes the order stable
    // when two leads have the same name, so no lead appears on two pages).
    @Transactional(readOnly = true)
    public LeadPageResponse getLeadsPage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be 0 or more");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("name").and(Sort.by("id")));
        Page<Lead> result = leadRepository.findAll(pageRequest);

        return new LeadPageResponse(result.getContent(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public Lead getLeadById(String id) {
        return findLeadOrThrow(id);
    }

    @Transactional(readOnly = true)
    public Lead getLeadByEmail(String email) {
        String normalizedEmail = normalizeEmail(email);
        return leadRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new LeadNotFoundException("No lead found with email " + normalizedEmail));
    }

    @Transactional(readOnly = true)
    public List<Lead> getLeadsByStatus(String status) {
        return leadRepository.findByStatus(normalizeStatus(status));
    }

    @Transactional(readOnly = true)
    public long countLeadsByStatus(String status) {
        return leadRepository.countByStatus(normalizeStatus(status));
    }

    @Transactional(readOnly = true)
    public List<Lead> searchLeadsByName(String keyword) {
        return leadRepository.findByNameContainingIgnoreCase(keyword.trim());
    }

    // LinkedHashMap keeps the keys in this order in the JSON response.
    @Transactional(readOnly = true)
    public Map<String, Long> getLeadSummary() {
        Map<String, Long> summary = new LinkedHashMap<>();
        summary.put("totalLeads", leadRepository.count());
        summary.put("newLeads", leadRepository.countByStatus("NEW"));
        summary.put("contactedLeads", leadRepository.countByStatus("CONTACTED"));
        summary.put("qualifiedLeads", leadRepository.countByStatus("QUALIFIED"));
        summary.put("lostLeads", leadRepository.countByStatus("LOST"));
        return summary;
    }

    // --------------------------------------------------------------- writes

    // POST /leads - the client chooses the id.
    @Transactional
    public Lead createLeadWithId(LeadRequest request) {
        String id = request.getId();
        if (id == null || id.isBlank()) {
            // id is mandatory for this endpoint only -> 400 (see GlobalExceptionHandler).
            throw new IllegalArgumentException("id is required for POST /leads (use POST /leads/auto to generate one)");
        }
        if (leadRepository.existsById(id.trim())) {
            throw new DuplicateLeadException("A lead with id " + id.trim() + " already exists");
        }
        return saveNewLead(id.trim(), request);
    }

    // POST /leads/auto - the server generates the id.
    // A random UUID never collides with an existing id, unlike "list size + 1"
    // which repeats an id after a delete.
    @Transactional
    public Lead createLeadWithAutoId(LeadRequest request) {
        String generatedId = UUID.randomUUID().toString();
        return saveNewLead(generatedId, request);
    }

    // PUT /leads/{id} - replace all fields of an existing lead.
    @Transactional
    public Lead updateLead(String id, LeadRequest request) {
        Lead lead = findLeadOrThrow(id);

        String email = normalizeEmail(request.getEmail());
        String phone = request.getPhone().trim();

        // The new email/phone may stay the same as before, but must not belong
        // to a DIFFERENT lead.
        if (leadRepository.existsByEmailAndIdNot(email, id)) {
            throw new DuplicateLeadException("A lead with email " + email + " already exists");
        }
        if (leadRepository.existsByPhoneAndIdNot(phone, id)) {
            throw new DuplicateLeadException("A lead with phone " + phone + " already exists");
        }

        lead.setName(request.getName().trim());
        lead.setEmail(email);
        lead.setPhone(phone);
        lead.setStatus(normalizeStatus(request.getStatus()));

        // saveAndFlush sends the UPDATE now (with "WHERE version = ?"), so a
        // unique-constraint or optimistic-lock conflict is thrown here and
        // becomes a 409, instead of failing later at commit time.
        return leadRepository.saveAndFlush(lead);
    }

    // PATCH /leads/{id}/status?status=... - change only the status.
    @Transactional
    public Lead updateLeadStatus(String id, String status) {
        String normalizedStatus = normalizeStatus(status);
        Lead lead = findLeadOrThrow(id);
        lead.setStatus(normalizedStatus);
        return leadRepository.saveAndFlush(lead);
    }

    @Transactional
    public void deleteLeadById(String id) {
        Lead lead = findLeadOrThrow(id);
        leadRepository.delete(lead);
    }

    // Returns how many leads were deleted (0 if none had that status).
    // @Transactional: either all matching leads are deleted or none are.
    @Transactional
    public long deleteLeadsByStatus(String status) {
        return leadRepository.deleteByStatus(normalizeStatus(status));
    }

    // -------------------------------------------------------------- helpers

    private Lead saveNewLead(String id, LeadRequest request) {
        String email = normalizeEmail(request.getEmail());
        String phone = request.getPhone().trim();

        // Friendly check first, so the client gets a clear message.
        // The unique constraints on the table still protect us if two requests
        // race past this check at the same time (see GlobalExceptionHandler).
        if (leadRepository.existsByEmail(email)) {
            throw new DuplicateLeadException("A lead with email " + email + " already exists");
        }
        if (leadRepository.existsByPhone(phone)) {
            throw new DuplicateLeadException("A lead with phone " + phone + " already exists");
        }

        Lead lead = new Lead(id, request.getName().trim(), email, phone, normalizeStatus(request.getStatus()));

        // saveAndFlush sends the INSERT now, so a constraint violation is thrown
        // here (and mapped to 409) rather than later at commit time.
        return leadRepository.saveAndFlush(lead);
    }

    private Lead findLeadOrThrow(String id) {
        return leadRepository.findById(id)
                .orElseThrow(() -> new LeadNotFoundException("No lead found with id " + id));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    // Checks the status and returns it in upper case.
    // Throws InvalidLeadStatusException (400) for anything else.
    public String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            throw new InvalidLeadStatusException(status);
        }
        String upperCaseStatus = status.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_STATUSES.contains(upperCaseStatus)) {
            throw new InvalidLeadStatusException(status);
        }
        return upperCaseStatus;
    }
}
