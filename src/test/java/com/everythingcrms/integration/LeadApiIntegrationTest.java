package com.everythingcrms.integration;

import com.everythingcrms.TestcontainersConfiguration;
import com.everythingcrms.entity.Lead;
import com.everythingcrms.repository.LeadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Full stack test: real Spring context + real PostgreSQL (Testcontainers).
// Proves the things a mock cannot: the unique constraints exist in the
// database, and concurrent duplicate requests end as one 201 and the rest 409.
@SpringBootTest(properties = "crm.demo-data.enabled=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LeadApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LeadRepository leadRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTable() {
        leadRepository.deleteAll();
    }

    private static String leadJson(String id, String email, String phone, String status) {
        String idPart = (id == null) ? "" : "\"id\":\"" + id + "\",";
        return "{" + idPart + "\"name\":\"Rahul Kumar\",\"email\":\"" + email
                + "\",\"phone\":\"" + phone + "\",\"status\":\"" + status + "\"}";
    }

    @Test
    void fullLeadLifecycle() throws Exception {
        mockMvc.perform(post("/leads").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson("L1", "Rahul@Gmail.com", "9000000001", "new")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("rahul@gmail.com"))
                .andExpect(jsonPath("$.status").value("NEW"));

        mockMvc.perform(get("/leads/L1")).andExpect(status().isOk());
        mockMvc.perform(get("/leads/search").param("email", "RAHUL@gmail.com"))
                .andExpect(jsonPath("$.id").value("L1"));
        mockMvc.perform(get("/leads/search/name").param("keyword", "kum"))
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(put("/leads/L1").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson(null, "rahul@gmail.com", "9000000009", "CONTACTED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("9000000009"));

        mockMvc.perform(patch("/leads/L1/status").param("status", "qualified"))
                .andExpect(jsonPath("$.status").value("QUALIFIED"));

        mockMvc.perform(get("/leads/status/QUALIFIED/count")).andExpect(jsonPath("$").value(1));
        mockMvc.perform(get("/leads/summary")).andExpect(jsonPath("$.qualifiedLeads").value(1));

        mockMvc.perform(delete("/leads/L1")).andExpect(status().isNoContent());
        mockMvc.perform(get("/leads/L1")).andExpect(status().isNotFound());
    }

    @Test
    void duplicateEmailOrPhoneOrIdReturns409() throws Exception {
        mockMvc.perform(post("/leads").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson("L1", "a@gmail.com", "9000000001", "NEW")))
                .andExpect(status().isCreated());

        // same email, different case
        mockMvc.perform(post("/leads/auto").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson(null, "A@GMAIL.com", "9000000002", "NEW")))
                .andExpect(status().isConflict());
        // same phone
        mockMvc.perform(post("/leads/auto").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson(null, "b@gmail.com", "9000000001", "NEW")))
                .andExpect(status().isConflict());
        // same id
        mockMvc.perform(post("/leads").contentType(MediaType.APPLICATION_JSON)
                        .content(leadJson("L1", "c@gmail.com", "9000000003", "NEW")))
                .andExpect(status().isConflict());

        assertEquals(1, leadRepository.count());
    }

    @Test
    void databaseUniqueConstraintRejectsDuplicateEvenWithoutServiceCheck() {
        leadRepository.saveAndFlush(new Lead("X1", "One", "same@gmail.com", "9000000001", "NEW"));

        // Going straight to the repository skips LeadService's existsByEmail check.
        // The insert must still fail because of uk_leads_email in the database.
        Lead duplicate = new Lead("X2", "Two", "same@gmail.com", "9000000002", "NEW");
        assertThrows(DataIntegrityViolationException.class, () -> leadRepository.saveAndFlush(duplicate));
    }

    @Test
    void statusIndexAndUniqueConstraintsExistInTheDatabase() {
        // Reads PostgreSQL's catalog to prove Hibernate really created them.
        List<String> indexNames = jdbcTemplate.queryForList(
                "select indexname from pg_indexes where tablename = 'leads'", String.class);

        assertTrue(indexNames.contains("idx_leads_status"));
        assertTrue(indexNames.contains("uk_leads_email"));
        assertTrue(indexNames.contains("uk_leads_phone"));
    }

    @Test
    void concurrentCreatesWithSameEmailProduceExactlyOneLead() throws Exception {
        int requestCount = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requestCount);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < requestCount; i++) {
                String phone = "90000000" + (10 + i);  // phones differ, email is the same
                tasks.add(() -> mockMvc.perform(post("/leads/auto").contentType(MediaType.APPLICATION_JSON)
                                .content(leadJson(null, "race@gmail.com", phone, "NEW")))
                        .andReturn().getResponse().getStatus());
            }

            int created = 0;
            int conflicts = 0;
            for (Future<Integer> result : pool.invokeAll(tasks)) {
                int httpStatus = result.get();
                if (httpStatus == 201) {
                    created++;
                } else if (httpStatus == 409) {
                    conflicts++;
                }
            }

            assertEquals(1, created);
            assertEquals(requestCount - 1, conflicts);
            assertEquals(1, leadRepository.count());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void pagingReturnsLeadsSortedByNameAcrossPages() throws Exception {
        leadRepository.save(new Lead("1", "Charan", "c@gmail.com", "9000000003", "NEW"));
        leadRepository.save(new Lead("2", "Asha", "a@gmail.com", "9000000001", "NEW"));
        leadRepository.save(new Lead("3", "Bala", "b@gmail.com", "9000000002", "NEW"));

        mockMvc.perform(get("/leads/page").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].name").value("Asha"))
                .andExpect(jsonPath("$.content[1].name").value("Bala"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/leads/page").param("page", "1").param("size", "2"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Charan"));

        mockMvc.perform(get("/leads/page").param("size", "500"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteByStatusRemovesOnlyThatStatus() throws Exception {
        leadRepository.save(new Lead("A", "A", "a@gmail.com", "9000000001", "LOST"));
        leadRepository.save(new Lead("B", "B", "b@gmail.com", "9000000002", "LOST"));
        leadRepository.save(new Lead("C", "C", "c@gmail.com", "9000000003", "NEW"));

        mockMvc.perform(delete("/leads/status/lost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedCount").value(2));

        assertEquals(1, leadRepository.count());
    }
}
