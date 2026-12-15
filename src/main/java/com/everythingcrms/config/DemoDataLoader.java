package com.everythingcrms.config;

import com.everythingcrms.entity.Lead;
import com.everythingcrms.repository.LeadRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// Inserts two sample leads when the app starts with an empty leads table,
// so GET /leads returns something straight away (like the old in-memory list did).
// Turned off with crm.demo-data.enabled=false (the tests do this).
@Component
@ConditionalOnProperty(name = "crm.demo-data.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataLoader implements CommandLineRunner {

    private final LeadRepository leadRepository;

    public DemoDataLoader(LeadRepository leadRepository) {
        this.leadRepository = leadRepository;
    }

    @Override
    public void run(String... args) {
        if (leadRepository.count() > 0) {
            return;
        }
        leadRepository.save(new Lead("1", "Mahindra", "mahindra@gmail.com", "9618112357", "CONTACTED"));
        leadRepository.save(new Lead("2", "Vyshu", "vyshu@gmail.com", "9876545633", "NEW"));
    }
}
