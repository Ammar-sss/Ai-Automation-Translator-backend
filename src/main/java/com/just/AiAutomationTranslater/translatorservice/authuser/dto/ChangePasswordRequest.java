package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import com.just.AiAutomationTranslater.translatorservice.common.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.ToString;

@Data
public class ChangePasswordRequest {

    @ToString.Exclude
    @NotBlank
    @MaxUtf8Bytes(72)
    private String currentPassword;

    @ToString.Exclude
    @NotBlank
    @MaxUtf8Bytes(72)
    private String newPassword;
}