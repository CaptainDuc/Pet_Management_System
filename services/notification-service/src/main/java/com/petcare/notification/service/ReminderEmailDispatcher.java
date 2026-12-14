package com.petcare.notification.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.Map;
import java.util.Objects;

@Component
@RequiredArgsConstructor
@Slf4j
public class ReminderEmailDispatcher {
    private final JdbcTemplate jdbc;
    private final JavaMailSender mailSender;
    private final BookingReminderClient reminders;
    @Value("${app.mail.from:no-reply@petcare.local}") private String from;

    private record Delivery(UUID id, UUID notificationId, UUID bookingId, UUID userId, String recipient,
                            String title, String body, int attempts, Map<String, Object> data) {}

    @Scheduled(fixedDelayString = "${app.mail.reminder-scan-ms:5000}")
    @Transactional
    public void sendNext() {
        var due = jdbc.query("""
                select d.id, d.notification_id, n.appointment_id, n.user_id, d.recipient, n.title, n.body, d.attempt_count,
                       n.data->>'startTime' as start_time, n.data->>'reminderRevision' as revision,
                       n.data->>'reminderMinutes' as minutes
                from notification_deliveries d join notifications n on n.id=d.notification_id
                where d.channel='EMAIL' and d.status in ('PENDING','FAILED') and d.next_attempt_at<=now()
                order by d.next_attempt_at,d.created_at limit 1 for update of d skip locked
                """, (rs, row) -> new Delivery(rs.getObject("id", UUID.class), rs.getObject("notification_id", UUID.class),
                rs.getObject("appointment_id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("recipient"),
                rs.getString("title"), rs.getString("body"), rs.getInt("attempt_count"), Map.of(
                    "startTime", Objects.requireNonNullElse(rs.getString("start_time"), ""),
                    "reminderRevision", Objects.requireNonNullElse(rs.getString("revision"), ""),
                    "reminderMinutes", Objects.requireNonNullElse(rs.getString("minutes"), ""))));
        if (due.isEmpty()) return;
        var delivery = due.getFirst();
        try {
            if (!reminders.isCurrent(delivery.bookingId(), delivery.userId(), delivery.data())) {
                jdbc.update("update notification_deliveries set status='DEAD_LETTERED',updated_at=now(),last_error='Appointment changed' where id=?", delivery.id());
                jdbc.update("update notifications set status='CANCELLED',updated_at=now() where id=?", delivery.notificationId());
                return;
            }
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(delivery.recipient());
            message.setSubject("PetCare Studio - " + delivery.title());
            message.setText("Xin chào,\n\n" + delivery.body() + "\n\nPetCare Studio");
            mailSender.send(message);
            jdbc.update("""
                    update notification_deliveries set status='SENT',attempt_count=attempt_count+1,
                    sent_at=now(),updated_at=now(),last_error=null where id=?
                    """, delivery.id());
        } catch (MailException | org.springframework.web.client.RestClientException ex) {
            int attempts = delivery.attempts() + 1;
            jdbc.update("""
                    update notification_deliveries set status=?,attempt_count=?,
                    next_attempt_at=now() + (? * interval '5 minutes'),updated_at=now(),last_error=? where id=?
                    """, attempts >= 8 ? "DEAD_LETTERED" : "FAILED", attempts, attempts,
                    ex.getClass().getSimpleName(), delivery.id());
            log.warn("Reminder email delivery {} failed on attempt {}", delivery.id(), attempts);
        }
    }
}
