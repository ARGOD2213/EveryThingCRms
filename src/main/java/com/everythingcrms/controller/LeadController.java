package com.everythingcrms.controller;

import com.everythingcrms.dto.LeadPageResponse;
import com.everythingcrms.dto.LeadRequest;
import com.everythingcrms.entity.Lead;
import com.everythingcrms.service.LeadService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// @RestController tells Spring this class handles HTTP API requests.
// It also converts Java return values like Lead, List, and Map into JSON responses.
//
// The controller only does HTTP work: read the request, call LeadService,
// choose the status code. Business rules live in LeadService.
// Errors (404, 409, 400) are thrown by the service as exceptions and turned
// into ProblemDetail JSON by GlobalExceptionHandler, so there is no
// if/else error handling here.
@RestController
@RequestMapping("/leads")
public class LeadController {

    private final LeadService leadService;

    // Constructor injection: Spring automatically passes the LeadService object here.
    public LeadController(LeadService leadService) {
        this.leadService = leadService;
    }

    // GET /leads -> 200 with all leads ([] if none).
    @GetMapping
    public List<Lead> getLeads() {
        return leadService.getAllLeads();
    }

    // GET /leads/page?page=0&size=20 -> 200 with one page of leads (sorted by name).
    // 400 if page < 0 or size is not 1..100.
    @GetMapping("/page")
    public LeadPageResponse getLeadsPage(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return leadService.getLeadsPage(page, size);
    }

    // GET /leads/{id} -> 200, or 404 if the id does not exist.
    @GetMapping("/{id}")
    public Lead getLeadById(@PathVariable String id) {
        return leadService.getLeadById(id);
    }

    // POST /leads -> 201. The client sends the id in the body.
    // 400 if the body is invalid, 409 if the id/email/phone is already used.
    @PostMapping
    public ResponseEntity<Lead> createLeadWithId(@Valid @RequestBody LeadRequest request) {
        Lead savedLead = leadService.createLeadWithId(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(savedLead);
    }

    // POST /leads/auto -> 201. The server generates the id.
    // 400 if the body is invalid, 409 if the email/phone is already used.
    @PostMapping("/auto")
    public ResponseEntity<Lead> createLeadWithAutoId(@Valid @RequestBody LeadRequest request) {
        Lead savedLead = leadService.createLeadWithAutoId(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(savedLead);
    }

    // PUT /leads/{id} -> 200 with the updated lead. Full update of all fields.
    @PutMapping("/{id}")
    public Lead updateLead(@PathVariable String id, @Valid @RequestBody LeadRequest request) {
        return leadService.updateLead(id, request);
    }

    // PATCH /leads/{id}/status?status=CONTACTED -> 200. Changes only the status.
    @PatchMapping("/{id}/status")
    public Lead updateLeadStatus(@PathVariable String id, @RequestParam String status) {
        return leadService.updateLeadStatus(id, status);
    }

    // DELETE /leads/{id} -> 204 No Content, or 404.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteLeadById(@PathVariable String id) {
        leadService.deleteLeadById(id);
        return ResponseEntity.noContent().build();
    }

    // GET /leads/status/{status} -> 200 with matching leads. 400 for an unknown status.
    @GetMapping("/status/{status}")
    public List<Lead> getLeadsByStatus(@PathVariable String status) {
        return leadService.getLeadsByStatus(status);
    }

    // GET /leads/status/{status}/count -> 200 with a number.
    @GetMapping("/status/{status}/count")
    public long countLeadsByStatus(@PathVariable String status) {
        return leadService.countLeadsByStatus(status);
    }

    // DELETE /leads/status/{status} -> 200 with how many were deleted, 404 if none matched.
    @DeleteMapping("/status/{status}")
    public ResponseEntity<Map<String, Object>> deleteLeadsByStatus(@PathVariable String status) {
        long deletedCount = leadService.deleteLeadsByStatus(status);

        if (deletedCount == 0) {
            return ResponseEntity.notFound().build();
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Leads deleted successfully");
        body.put("deletedCount", deletedCount);
        return ResponseEntity.ok(body);
    }

    // GET /leads/search?email=test@gmail.com -> 200, or 404.
    @GetMapping("/search")
    public Lead getLeadByEmail(@RequestParam String email) {
        return leadService.getLeadByEmail(email);
    }

    // GET /leads/search/name?keyword=mah -> 200 with leads whose name contains the keyword.
    @GetMapping("/search/name")
    public ResponseEntity<List<Lead>> searchLeadsByName(@RequestParam String keyword) {
        if (keyword.isBlank()) {
            throw new IllegalArgumentException("Search keyword is required");
        }
        return ResponseEntity.ok(leadService.searchLeadsByName(keyword));
    }

    // GET /leads/summary -> 200 with total and per-status counts.
    @GetMapping("/summary")
    public Map<String, Long> getLeadSummary() {
        return leadService.getLeadSummary();
    }
}
