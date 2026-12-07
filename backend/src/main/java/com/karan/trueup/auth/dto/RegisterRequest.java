package com.karan.trueup.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Country is optional (ISO code such as IN); when it is left out the configured default is used. */
public record RegisterRequest(
        @NotBlank @Size(max = 200) String businessName,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(max = 200) String password,
        @Size(max = 120) String fullName,
        @Size(max = 2) String country) {

    public RegisterRequest(String businessName, String email, String password) {
        this(businessName, email, password, null, null);
    }
}
