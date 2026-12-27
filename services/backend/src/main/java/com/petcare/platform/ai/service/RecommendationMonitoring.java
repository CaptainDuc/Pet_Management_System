package com.petcare.platform.ai.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

@Service
@RequiredArgsConstructor
public class RecommendationMonitoring {
    static final String ENGINE_TIMER = "petcare.recommendation.engine";
    private static final ZoneId STUDIO = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcClient db;
    private final MeterRegistry meters;
    private final Instant monitoringSince = Instant.now();

    public record RecommendationDay(LocalDate date, long requests, long offered, long displayed, long selected,
                                    long firstSelected, long feedback, long noCandidates, long adaptive,
                                    long explicitPriority, long invalidProfile) {}
    public record Traffic(long calls, long errors, Double meanMillis) {}
    public record Overview(Instant measuredAt, Instant monitoringSince, List<RecommendationDay> daily,
                           Traffic recommendationEngine, Traffic backendHttp) {}

    @Transactional(readOnly = true)
    public Overview read(int days) {
        var now = ZonedDateTime.now(STUDIO);
        var from = now.toLocalDate().minusDays(days - 1L);
        // Collapse up to three options into one request before counting. A selection
        // does not imply a DISPLAYED event, e.g. when choosing from a comparison.
        var daily = db.sql("""
                WITH per_request AS (
                    SELECT r.id, (r.generated_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS day,
                           r.candidate_count, r.ranking_mode,
                           bool_or(o.id IS NOT NULL) AS offered,
                           bool_or(o.displayed_at IS NOT NULL) AS displayed,
                           bool_or(o.selected_at IS NOT NULL) AS selected,
                           bool_or(o.selected_at IS NOT NULL AND o.offered_rank = 1) AS first_selected,
                           bool_or(f.recommendation_id IS NOT NULL) AS feedback
                    FROM recommendation_requests r
                    LEFT JOIN recommendation_options o ON o.recommendation_id = r.id AND o.offered_rank IS NOT NULL
                    LEFT JOIN recommendation_feedback f ON f.recommendation_id = r.id AND f.option_id = o.id
                    WHERE r.generated_at >= :start AND r.generated_at <= :end
                      AND r.model_version IN ('knowledge-based-v1', 'adaptive-v2')
                      AND r.ranking_mode <> 'MIXED_V1'
                    GROUP BY r.id
                )
                SELECT day, count(*), count(*) FILTER (WHERE offered), count(*) FILTER (WHERE displayed),
                       count(*) FILTER (WHERE selected), count(*) FILTER (WHERE first_selected),
                       count(*) FILTER (WHERE feedback), count(*) FILTER (WHERE candidate_count = 0),
                       count(*) FILTER (WHERE ranking_mode = 'ADAPTIVE'),
                       count(*) FILTER (WHERE ranking_mode = 'EXPLICIT_PRIORITY'),
                       count(*) FILTER (WHERE ranking_mode = 'INVALID_PROFILE')
                FROM per_request GROUP BY day ORDER BY day
                """).param("start", from.atStartOfDay(STUDIO).toOffsetDateTime())
                .param("end", now.toOffsetDateTime())
                .query((rs, row) -> new RecommendationDay(rs.getObject(1, LocalDate.class),
                        rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                        rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getLong(11))).list();
        return new Overview(now.toInstant(), monitoringSince, daily,
                traffic(ENGINE_TIMER, t -> "error".equals(t.getId().getTag("result"))),
                traffic("http.server.requests", t -> "SERVER_ERROR".equals(t.getId().getTag("outcome"))));
    }

    private Traffic traffic(String name, Predicate<Timer> failed) {
        long calls = 0, errors = 0;
        double millis = 0;
        for (Timer timer : meters.find(name).timers()) {
            long count = timer.count();
            calls += count;
            if (failed.test(timer)) errors += count;
            millis += timer.totalTime(TimeUnit.MILLISECONDS);
        }
        return new Traffic(calls, errors, calls == 0 ? null : Math.round(millis * 10 / calls) / 10.0);
    }
}
