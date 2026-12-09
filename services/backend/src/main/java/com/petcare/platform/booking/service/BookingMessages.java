package com.petcare.platform.booking.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BookingMessages {
    private final JdbcClient jdbc;

    public record ThreadSummary(UUID bookingId, String customerName, String petName, Instant startTime,
                                long latestId, String latestMessage, Instant sentAt, long unreadCount) {}
    public record Message(long id, String message, Instant sentAt) {}

    void append(UUID bookingId, String message) {
        jdbc.sql("insert into booking_customer_messages(booking_id, message) values (?, ?)")
                .params(bookingId, message).update();
    }

    public List<ThreadSummary> inbox(boolean unreadOnly) {
        return jdbc.sql("""
                with latest as (
                    select distinct on (booking_id) booking_id, id, message, sent_at,
                           count(*) filter (where read_at is null) over (partition by booking_id) as unread_count
                    from booking_customer_messages
                    where not :unreadOnly or read_at is null
                    order by booking_id, id desc
                )
                select m.booking_id, u.full_name as customer_name, p.name as pet_name,
                       (select min(t.start_time) from booking_items i join time_slots t on t.id=i.time_slot_id
                        where i.booking_id=b.id) as start_time,
                       m.id as latest_id, m.message as latest_message, m.sent_at, m.unread_count
                from latest m join bookings b on b.id=m.booking_id
                join users u on u.id=b.customer_id join pets p on p.id=b.pet_id
                order by m.sent_at desc, m.id desc
                """).param("unreadOnly", unreadOnly).query(ThreadSummary.class).list();
    }

    public List<Message> thread(UUID bookingId) {
        return jdbc.sql("select id, message, sent_at from booking_customer_messages where booking_id=? order by id")
                .param(bookingId).query(Message.class).list();
    }

    public void markRead(UUID bookingId, long throughId) {
        jdbc.sql("""
                update booking_customer_messages set read_at=clock_timestamp()
                where booking_id=:booking and read_at is null and id<=:through
                and exists (select 1 from booking_customer_messages where booking_id=:booking and id=:through)
                """).param("booking", bookingId).param("through", throughId).update();
    }
}
