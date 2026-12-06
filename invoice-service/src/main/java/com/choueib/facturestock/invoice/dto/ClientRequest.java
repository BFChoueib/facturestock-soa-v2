package com.choueib.facturestock.invoice.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ClientRequest(
        @NotBlank(message = "name must not be blank")
        @Size(max = 100, message = "name must be at most 100 characters")
        String name,

        @Email(message = "email must be a valid address")
        @Size(max = 100, message = "email must be at most 100 characters")
        String email,

        @Pattern(regexp = "^$|^\\+?[0-9 ]{6,15}$", message = "phone must contain 6 to 15 digits, spaces and an optional leading +")
        String phone,

        @Size(max = 200, message = "address must be at most 200 characters")
        String address,

        @Size(max = 30, message = "taxId must be at most 30 characters")
        String taxId
) {
}
