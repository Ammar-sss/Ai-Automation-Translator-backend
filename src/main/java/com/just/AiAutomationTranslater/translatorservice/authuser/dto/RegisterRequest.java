package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import com.just.AiAutomationTranslater.translatorservice.common.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.ToString;

@Data
public class RegisterRequest {

    @NotBlank(message = "User name must not be blank")
    @Size(max = 50, message = "User name must be at most 50 characters")
    @Pattern(regexp = "^[^\\x00]*$", message = "User name must not contain null characters")
    private String username;

    @NotBlank(message = "Email must not be blank")
    @Email(message = "invalid email format")
    private String email;

    @NotBlank(message = "Password must not be blank")
    @Size(min = 8, message = "Password must be at least 8 characters")
    @MaxUtf8Bytes(value = 72, message = "Password is too long (max 72 bytes; non-Latin characters use 2 or more bytes each)")
    @ToString.Exclude
    private String password;
}
