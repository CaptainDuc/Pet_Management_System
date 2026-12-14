package com.petcare.platform.analytics.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AnalyticsService {
    private static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcClient jdbc;

    public record ServiceCount(UUID serviceId, String name, long quantity) {}
    public record Ratings(long count, BigDecimal average) {}
    public record Feedback(UUID bookingId, int rating, String comment, boolean published) {}
    public record Dashboard(String month, BigDecimal totalRevenue, long paidBookings, long totalBookings,
                            long completedBookings, long activePets, Ratings ratings,
                            List<ServiceCount> services, List<Feedback> recentFeedback) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard getDashboardStats() {
        YearMonth month = YearMonth.now(CLINIC_ZONE);
        var period = Map.of(
                "start", Timestamp.from(month.atDay(1).atStartOfDay(CLINIC_ZONE).toInstant()),
                "end", Timestamp.from(month.plusMonths(1).atDay(1).atStartOfDay(CLINIC_ZONE).toInstant()));

        BigDecimal revenue = jdbc.sql("""
                select coalesce(sum(total_amount), 0) from bookings
                where payment_status = 'PAID' and paid_at >= :start and paid_at < :end
                """).params(period).query(BigDecimal.class).single();
        long paid = jdbc.sql("""
                select count(*) from bookings
                where payment_status = 'PAID' and paid_at >= :start and paid_at < :end
                """).params(period).query(Long.class).single();
        long bookings = jdbc.sql("""
                select count(*) from bookings where created_at >= :start and created_at < :end
                """).params(period).query(Long.class).single();
        long completed = jdbc.sql("""
                select count(distinct booking_id) from booking_status_history
                where to_status = 'COMPLETED' and from_status is distinct from 'COMPLETED'
                  and changed_at >= :start and changed_at < :end
                """).params(period).query(Long.class).single();
        long activePets = jdbc.sql("select count(*) from pets where is_active").query(Long.class).single();
        var ratings = jdbc.sql("""
                select count(*) as count, round(avg(rating), 1) as average from reviews
                where is_published and created_at >= :start and created_at < :end
                """).params(period).query(Ratings.class).single();
        var services = jdbc.sql("""
                select s.id as service_id, s.name, count(*) as quantity
                from bookings b join booking_items i on i.booking_id = b.id join services s on s.id = i.service_id
                where b.created_at >= :start and b.created_at < :end
                group by s.id, s.name order by quantity desc, s.name, s.id
                """).params(period).query(ServiceCount.class).list();
        var feedback = jdbc.sql("""
                select booking_id, rating, comment, is_published as published from reviews
                where created_at >= :start and created_at < :end order by created_at desc, id limit 5
                """).params(period).query(Feedback.class).list();
        return new Dashboard(month.toString(), revenue, paid, bookings, completed, activePets, ratings, services, feedback);
    }
}
