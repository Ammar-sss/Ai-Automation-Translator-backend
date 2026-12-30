package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import com.just.AiAutomationTranslater.translatorservice.common.validation.MaxUtf8Bytes;
import lombok.Data;
import lombok.ToString;

@Data
public class DeleteMyAccountRequest {
    @ToString.Exclude
    @MaxUtf8Bytes(72)
    private String password;
}