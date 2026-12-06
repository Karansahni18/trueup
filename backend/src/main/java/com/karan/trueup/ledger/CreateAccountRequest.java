package com.karan.trueup.ledger;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
        @NotBlank @Pattern(regexp = "[0-9]{4,6}", message = "must be 4 to 6 digits") String code,
        @NotBlank @Size(max = 100) String name,
        @NotBlank String type) {
}