package com.everythingcrms.exception;

// Thrown by LeadService when the id, email or phone is already used by another lead.
// GlobalExceptionHandler turns it into 409 Conflict.
public class DuplicateLeadException extends RuntimeException {

    public DuplicateLeadException(String message) {
        super(message);
    }
}
