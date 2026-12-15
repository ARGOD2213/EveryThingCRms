package com.everythingcrms.exception;

// Thrown by LeadService when no lead has the given id or email.
// GlobalExceptionHandler turns it into 404 Not Found.
public class LeadNotFoundException extends RuntimeException {

    public LeadNotFoundException(String message) {
        super(message);
    }
}
