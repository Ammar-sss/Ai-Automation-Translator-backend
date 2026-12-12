package com.just.AiAutomationTranslater.translatorservice.role.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RoleDTO {

    private Long id;

    @NotBlank(message = "Role name must not be empty")
    @Size(max = 255, message = "Role name must be at most 255 characters")
    @Pattern(regexp = "^[^\\x00]*$", message = "Role name must not contain null characters")
    private String roleName;
}
