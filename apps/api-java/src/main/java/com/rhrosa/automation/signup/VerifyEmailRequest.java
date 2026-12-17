package com.rhrosa.automation.signup;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VerifyEmailRequest(@NotBlank(message = "Informe o token") @Size(max = 200) String token) {
}
