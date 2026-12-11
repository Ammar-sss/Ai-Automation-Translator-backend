package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RefreshTokenRequest {

    @NotBlank(message = "Refresh token must not be blank")
    @Size(max = 4096, message = "Refresh token must not exceed 4096 characters")
    private String refreshToken;
}