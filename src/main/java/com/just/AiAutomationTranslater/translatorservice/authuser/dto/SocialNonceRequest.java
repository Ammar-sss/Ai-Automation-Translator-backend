package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class SocialNonceRequest {

    @NotBlank
    @Pattern(regexp = "(?i)^google$")
    private String provider;
}