package com.everythingcrms.controller;

import com.everythingcrms.dto.LeadRequest;
import com.everythingcrms.entity.Lead;
import com.everythingcrms.exception.DuplicateLeadException;
import com.everythingcrms.exception.InvalidLeadStatusException;
import com.everythingcrms.exception.LeadNotFoundException;
import com.everythingcrms.service.LeadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Web-layer slice test: only LeadController + GlobalExceptionHandler are loaded,
// LeadService is a mock. Proves the HTTP contract: status codes and the
// ProblemDetail error body.
@WebMvcTest(LeadController.class)
class LeadControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LeadService leadService;

    @Test
    void createReturns201WithTheSavedLead() throws Exception {
        when(leadService.createLeadWithAutoId(any(LeadRequest.class)))
                .thenReturn(new Lead("abc", "Rahul", "rahul@gmail.com", "9000000001", "NEW"));

        mockMvc.perform(post("/leads/auto")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Rahul","email":"rahul@gmail.com","phone":"9000000001","status":"NEW"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("abc"))
                .andExpect(jsonPath("$.version").doesNotExist());
    }

    @Test
    void invalidBodyReturns400WithEveryFieldError() throws Exception {
        mockMvc.perform(post("/leads/auto")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email","phone":"12","status":"WON"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid Lead Data"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.status").exists());

        // The service is never called when validation fails.
        verify(leadService, never()).createLeadWithAutoId(any());
    }

    @Test
    void duplicateReturns409ProblemDetail() throws Exception {
        when(leadService.createLeadWithAutoId(any(LeadRequest.class)))
                .thenThrow(new DuplicateLeadException("A lead with email rahul@gmail.com already exists"));

        mockMvc.perform(post("/leads/auto")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Rahul","email":"rahul@gmail.com","phone":"9000000001","status":"NEW"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("A lead with email rahul@gmail.com already exists"));
    }

    @Test
    void unknownIdReturns404() throws Exception {
        when(leadService.getLeadById("99")).thenThrow(new LeadNotFoundException("No lead found with id 99"));

        mockMvc.perform(get("/leads/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("No lead found with id 99"));
    }

    @Test
    void invalidStatusInUrlReturns400() throws Exception {
        when(leadService.getLeadsByStatus("WON")).thenThrow(new InvalidLeadStatusException("WON"));

        mockMvc.perform(get("/leads/status/WON"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchWithoutStatusParamReturns400() throws Exception {
        mockMvc.perform(patch("/leads/1/status"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchStatusReturnsUpdatedLead() throws Exception {
        when(leadService.updateLeadStatus(eq("1"), eq("QUALIFIED")))
                .thenReturn(new Lead("1", "Rahul", "rahul@gmail.com", "9000000001", "QUALIFIED"));

        mockMvc.perform(patch("/leads/1/status").param("status", "QUALIFIED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUALIFIED"));
    }

    @Test
    void blankSearchKeywordReturns400() throws Exception {
        mockMvc.perform(get("/leads/search/name").param("keyword", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteByStatusReturns404WhenNothingDeleted() throws Exception {
        when(leadService.deleteLeadsByStatus("LOST")).thenReturn(0L);

        mockMvc.perform(delete("/leads/status/LOST"))
                .andExpect(status().isNotFound());
    }
}
