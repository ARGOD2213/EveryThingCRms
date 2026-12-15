package com.everythingcrms.exception;

// Thrown when a status in the URL (path variable or ?status=) is not one of
// NEW, CONTACTED, QUALIFIED, LOST. GlobalExceptionHandler turns it into 400.
// (Status inside a JSON body is checked by @Pattern on LeadRequest instead.)
public class InvalidLeadStatusException extends RuntimeException {

    public InvalidLeadStatusException(String status) {
        super("Invalid Lead Status: " + status + ". Allowed: NEW, CONTACTED, QUALIFIED, LOST");
    }
}
