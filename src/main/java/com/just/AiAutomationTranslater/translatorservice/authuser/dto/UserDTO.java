package com.just.AiAutomationTranslater.translatorservice.authuser.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserDTO {

    private Long id;
    private String username;
    private String email;
    private boolean enabled;
    @JsonProperty("google_linked")
    private boolean googleLinked;
    @JsonProperty("email_verified")
    private boolean emailVerified;
    @JsonProperty("linked_providers")
    private List<String> linkedProviders;

    public UserDTO(Long id, String username, String email, boolean enabled) {
        this.id = id;
        this.username = username;
        this.email = email;
        this.enabled = enabled;
    }

}
