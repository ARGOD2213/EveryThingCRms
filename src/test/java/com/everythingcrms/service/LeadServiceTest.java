package com.everythingcrms.service;

import com.everythingcrms.dto.LeadRequest;
import com.everythingcrms.entity.Lead;
import com.everythingcrms.exception.DuplicateLeadException;
import com.everythingcrms.exception.InvalidLeadStatusException;
import com.everythingcrms.exception.LeadNotFoundException;
import com.everythingcrms.repository.LeadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Plain unit tests: the repository is a Mockito mock, no Spring, no database.
// They prove the business rules in LeadService.
class LeadServiceTest {

    private LeadRepository leadRepository;
    private LeadService leadService;

    @BeforeEach
    void setUp() {
        leadRepository = mock(LeadRepository.class);
        leadService = new LeadService(leadRepository);
        // saveAndFlush returns the same object it was given
        when(leadRepository.saveAndFlush(any(Lead.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void createWithAutoIdNormalizesEmailAndStatusAndGeneratesId() {
        LeadRequest request = new LeadRequest(null, " Rahul ", "Rahul@Gmail.com", "9000000001", "new");

        Lead saved = leadService.createLeadWithAutoId(request);

        assertNotNull(saved.getId());
        assertEquals("Rahul", saved.getName());
        assertEquals("rahul@gmail.com", saved.getEmail());
        assertEquals("NEW", saved.getStatus());
    }

    @Test
    void createRejectsDuplicateEmailIgnoringCase() {
        when(leadRepository.existsByEmail("rahul@gmail.com")).thenReturn(true);
        LeadRequest request = new LeadRequest(null, "Rahul", "RAHUL@gmail.com", "9000000001", "NEW");

        assertThrows(DuplicateLeadException.class, () -> leadService.createLeadWithAutoId(request));
        verify(leadRepository, never()).saveAndFlush(any());
    }

    @Test
    void createRejectsDuplicatePhone() {
        when(leadRepository.existsByPhone("9000000001")).thenReturn(true);
        LeadRequest request = new LeadRequest(null, "Rahul", "rahul@gmail.com", "9000000001", "NEW");

        assertThrows(DuplicateLeadException.class, () -> leadService.createLeadWithAutoId(request));
        verify(leadRepository, never()).saveAndFlush(any());
    }

    @Test
    void createWithIdRejectsExistingId() {
        when(leadRepository.existsById("7")).thenReturn(true);
        LeadRequest request = new LeadRequest("7", "Rahul", "rahul@gmail.com", "9000000001", "NEW");

        assertThrows(DuplicateLeadException.class, () -> leadService.createLeadWithId(request));
    }

    @Test
    void createWithIdRequiresId() {
        LeadRequest request = new LeadRequest(" ", "Rahul", "rahul@gmail.com", "9000000001", "NEW");

        assertThrows(IllegalArgumentException.class, () -> leadService.createLeadWithId(request));
    }

    @Test
    void createWithIdSavesTheGivenId() {
        LeadRequest request = new LeadRequest("7", "Rahul", "rahul@gmail.com", "9000000001", "QUALIFIED");

        leadService.createLeadWithId(request);

        ArgumentCaptor<Lead> captor = ArgumentCaptor.forClass(Lead.class);
        verify(leadRepository).saveAndFlush(captor.capture());
        assertEquals("7", captor.getValue().getId());
        assertEquals("QUALIFIED", captor.getValue().getStatus());
    }

    @Test
    void getLeadByIdThrowsWhenMissing() {
        when(leadRepository.findById("99")).thenReturn(Optional.empty());

        assertThrows(LeadNotFoundException.class, () -> leadService.getLeadById("99"));
    }

    @Test
    void updateChangesAllFields() {
        Lead existing = new Lead("1", "Old", "old@gmail.com", "9000000001", "NEW");
        when(leadRepository.findById("1")).thenReturn(Optional.of(existing));
        LeadRequest request = new LeadRequest(null, "New Name", "new@gmail.com", "9000000002", "lost");

        Lead updated = leadService.updateLead("1", request);

        assertEquals("New Name", updated.getName());
        assertEquals("new@gmail.com", updated.getEmail());
        assertEquals("9000000002", updated.getPhone());
        assertEquals("LOST", updated.getStatus());
    }

    @Test
    void updateRejectsEmailUsedByAnotherLead() {
        Lead existing = new Lead("1", "Old", "old@gmail.com", "9000000001", "NEW");
        when(leadRepository.findById("1")).thenReturn(Optional.of(existing));
        when(leadRepository.existsByEmailAndIdNot("taken@gmail.com", "1")).thenReturn(true);
        LeadRequest request = new LeadRequest(null, "Old", "taken@gmail.com", "9000000001", "NEW");

        assertThrows(DuplicateLeadException.class, () -> leadService.updateLead("1", request));
    }

    @Test
    void updateStatusRejectsUnknownStatusBeforeTouchingTheDatabase() {
        assertThrows(InvalidLeadStatusException.class, () -> leadService.updateLeadStatus("1", "WON"));
        verify(leadRepository, never()).findById(any());
    }

    @Test
    void deleteThrowsWhenMissing() {
        when(leadRepository.findById("99")).thenReturn(Optional.empty());

        assertThrows(LeadNotFoundException.class, () -> leadService.deleteLeadById("99"));
        verify(leadRepository, never()).delete(any());
    }

    @Test
    void deleteByStatusUsesUpperCaseStatus() {
        when(leadRepository.deleteByStatus("LOST")).thenReturn(3L);

        assertEquals(3L, leadService.deleteLeadsByStatus("lost"));
    }

    @Test
    void normalizeStatusAcceptsAnyCaseAndRejectsOthers() {
        assertEquals("CONTACTED", leadService.normalizeStatus(" contacted "));
        assertThrows(InvalidLeadStatusException.class, () -> leadService.normalizeStatus(""));
        assertThrows(InvalidLeadStatusException.class, () -> leadService.normalizeStatus(null));
        assertThrows(InvalidLeadStatusException.class, () -> leadService.normalizeStatus("OPEN"));
    }

    @Test
    void pageRejectsBadPageOrSize() {
        assertThrows(IllegalArgumentException.class, () -> leadService.getLeadsPage(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> leadService.getLeadsPage(0, 0));
        assertThrows(IllegalArgumentException.class, () -> leadService.getLeadsPage(0, 101));
    }

    @Test
    void summaryCountsEveryStatus() {
        when(leadRepository.count()).thenReturn(4L);
        when(leadRepository.countByStatus("NEW")).thenReturn(1L);
        when(leadRepository.countByStatus("CONTACTED")).thenReturn(2L);
        when(leadRepository.countByStatus("QUALIFIED")).thenReturn(1L);
        when(leadRepository.countByStatus("LOST")).thenReturn(0L);

        Map<String, Long> summary = leadService.getLeadSummary();

        assertEquals(4L, summary.get("totalLeads"));
        assertEquals(1L, summary.get("newLeads"));
        assertEquals(2L, summary.get("contactedLeads"));
        assertEquals(1L, summary.get("qualifiedLeads"));
        assertEquals(0L, summary.get("lostLeads"));
    }
}
