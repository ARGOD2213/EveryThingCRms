package com.everythingcrms.dto;

import com.everythingcrms.entity.Lead;

import java.util.List;

// One page of leads for GET /leads/page.
// A small own class instead of returning Spring's Page object directly,
// so the JSON shape is simple and does not change with Spring versions.
public class LeadPageResponse {

    private final List<Lead> content;
    private final int page;
    private final int size;
    private final long totalElements;
    private final int totalPages;

    public LeadPageResponse(List<Lead> content, int page, int size, long totalElements, int totalPages) {
        this.content = content;
        this.page = page;
        this.size = size;
        this.totalElements = totalElements;
        this.totalPages = totalPages;
    }

    public List<Lead> getContent() {
        return content;
    }

    public int getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    public long getTotalElements() {
        return totalElements;
    }

    public int getTotalPages() {
        return totalPages;
    }
}
