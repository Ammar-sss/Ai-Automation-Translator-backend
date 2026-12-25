package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import com.just.AiAutomationTranslater.translatorservice.common.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.ToString;

@Data
public class VerifyEmailRequest {
    @NotBlank
    @Email
    private String email;

    @ToString.Exclude
    @NotBlank
    @Pattern(regexp = "\\d{6}", message = "Code must be 6 digits")
    private String code;

    @ToString.Exclude
    @NotBlank
    @MaxUtf8Bytes(72)
    private String password;
}