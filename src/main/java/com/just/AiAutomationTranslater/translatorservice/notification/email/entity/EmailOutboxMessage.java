package com.just.AiAutomationTranslater.translatorservice.notification.email.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "notification_email_outbox")
public class EmailOutboxMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EmailOutboxType type;

    @Column(name = "recipient_email", nullable = false, length = 320)
    private String recipientEmail;

    @Column(nullable = false, length = 255)
    private String username;

    @Column(name = "encrypted_code", nullable = false, length = 128)
    private String encryptedCode;

    @Column(name = "locale_tag", nullable = false, length = 32)
    private String localeTag;

    @Column(name = "expiration_minutes")
    private Long expirationMinutes;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private EmailOutboxStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "last_failure", length = 32)
    private String lastFailure;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public EmailOutboxMessage(
            EmailOutboxType type,
            String recipientEmail,
            String username,
            String encryptedCode,
            String localeTag,
            Long expirationMinutes,
            Instant expiresAt,
            Instant createdAt) {
        this.type = type;
        this.recipientEmail = recipientEmail;
        this.username = username;
        this.encryptedCode = encryptedCode;
        this.localeTag = localeTag;
        this.expirationMinutes = expirationMinutes;
        this.expiresAt = expiresAt;
        this.status = EmailOutboxStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = createdAt;
        this.createdAt = createdAt;
    }

    public void claim(Instant now) {
        status = EmailOutboxStatus.IN_PROGRESS;
        attemptCount++;
        lockedAt = now;
    }

    public void markSent(Instant now) {
        status = EmailOutboxStatus.SENT;
        sentAt = now;
        lockedAt = null;
        lastFailure = null;
    }

    public void scheduleRetry(Instant retryAt, String failure) {
        status = EmailOutboxStatus.PENDING;
        nextAttemptAt = retryAt;
        lockedAt = null;
        lastFailure = failure;
    }

    public void markFailed(Instant now, String failure) {
        status = EmailOutboxStatus.FAILED;
        lockedAt = null;
        lastFailure = failure;
        nextAttemptAt = now;
    }
}