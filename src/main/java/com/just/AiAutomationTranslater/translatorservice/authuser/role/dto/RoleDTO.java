package com.just.AiAutomationTranslater.translatorservice.authuser.role.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RoleDTO {

    private Long id;

    @NotBlank(message = "{validation.role.name.required}")
    @Size(max = 255, message = "{validation.role.name.too.long}")
    @Pattern(regexp = "^[^\\x00]*$", message = "{validation.role.name.null.character}")
    private String roleName;
}
