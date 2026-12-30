package com.just.AiAutomationTranslater.translatorservice.authuser.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.time.Instant;
import java.util.Locale;

@Getter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(
        name = "user_identities",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_user_identities_issuer_subject",
                columnNames = {"issuer", "subject"}),
        indexes = @Index(name = "idx_user_identities_user_id", columnList = "user_id"))
public class UserIdentity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @ToString.Exclude
    private User user;

    @NotBlank
    @Column(nullable = false, length = 255, updatable = false)
    private String issuer;

    @NotBlank
    @Column(nullable = false, length = 255, updatable = false)
    private String subject;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    private void normalizeAndSetCreationTime() {
        issuer = issuer == null ? null : issuer.trim().toLowerCase(Locale.ROOT);
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}