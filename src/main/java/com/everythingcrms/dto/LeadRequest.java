package com.everythingcrms.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// The JSON body for POST /leads, POST /leads/auto and PUT /leads/{id}.
//
// The annotations are checked by Spring when the controller parameter has @Valid.
// If any rule fails, the controller method is NOT called; GlobalExceptionHandler
// returns 400 with the list of field errors.
public class LeadRequest {

    // Only used by POST /leads (client chooses the id). Ignored by the other endpoints.
    @Size(max = 64, message = "id must be at most 64 characters")
    private String id;

    @NotBlank(message = "name is required")
    @Size(max = 255, message = "name must be at most 255 characters")
    private String name;

    @NotBlank(message = "email is required")
    @Email(message = "email must be a valid email address")
    @Size(max = 254, message = "email must be at most 254 characters")
    private String email;

    // Digits only, optional leading +, 7 to 15 digits (international phone length).
    @NotBlank(message = "phone is required")
    @Pattern(regexp = "^\\+?[0-9]{7,15}$", message = "phone must be 7 to 15 digits, optional leading +")
    private String phone;

    @NotBlank(message = "status is required")
    @Pattern(regexp = "(?i)NEW|CONTACTED|QUALIFIED|LOST",
            message = "status must be one of NEW, CONTACTED, QUALIFIED, LOST")
    private String status;

    public LeadRequest() {
    }

    public LeadRequest(String id, String name, String email, String phone, String status) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.status = status;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getStatus() {
        return status;
    }

    public void setId(String id) {
        this.id = id;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
