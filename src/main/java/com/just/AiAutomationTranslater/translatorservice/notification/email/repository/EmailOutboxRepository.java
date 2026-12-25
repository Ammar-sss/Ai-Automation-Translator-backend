package com.just.AiAutomationTranslater.translatorservice.notification.email.repository;

import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxMessage;
import com.just.AiAutomationTranslater.translatorservice.notification.email.entity.EmailOutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface EmailOutboxRepository extends JpaRepository<EmailOutboxMessage, Long> {

    @Query(value = """
            SELECT * FROM notification_email_outbox
             WHERE (status = 'PENDING' AND next_attempt_at <= :now)
                OR (status = 'IN_PROGRESS' AND locked_at < :staleBefore)
             ORDER BY created_at, id
             LIMIT 1
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<EmailOutboxMessage> findNextForDelivery(
            @Param("now") Instant now,
            @Param("staleBefore") Instant staleBefore);

    @Modifying
    @Query("""
            delete from EmailOutboxMessage message
             where (message.status = :sent and message.sentAt < :cutoff)
                or (message.status = :failed and message.createdAt < :cutoff)
            """)
    int deleteTerminalBefore(
            @Param("sent") EmailOutboxStatus sent,
            @Param("failed") EmailOutboxStatus failed,
            @Param("cutoff") Instant cutoff);
}