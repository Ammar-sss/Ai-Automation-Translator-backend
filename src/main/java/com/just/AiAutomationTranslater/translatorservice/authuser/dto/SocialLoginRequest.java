package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;

@Data
public class SocialLoginRequest {

    @NotBlank
    @Pattern(regexp = "(?i)^google$")
    private String provider;

    @NotBlank
    @Size(max = 16384)
    @ToString.Exclude
    private String idToken;

    @NotBlank
    @Size(max = 128)
    @ToString.Exclude
    private String nonce;
}