package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation.StudyResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@RequiredArgsConstructor
public class RecommendationStudy {
    private final JdbcClient db;
    public record Status(int protocol, int arm, boolean submitted) {}
    public record Metrics(boolean explained, int participants, int priceCases, int explainedFirst,
                          BigDecimal understoodPercent, BigDecimal firstChoicePercent,
                          BigDecimal declinedPercent, BigDecimal clarity, BigDecimal satisfaction) {}

    // Independent bits choose case order and which case has a score explanation.
    private static int arm(UUID customer) { return customer.hashCode() & 3; }

    public Status status(UUID customer) {
        boolean submitted = db.sql("SELECT EXISTS(SELECT 1 FROM recommendation_study WHERE customer_id = ?)")
                .param(customer).query(Boolean.class).single();
        return new Status(1, arm(customer), submitted);
    }

    @Transactional
    public Status submit(UUID customer, StudyResponse body) {
        if (body.arm() != arm(customer)) throw new ResponseStatusException(CONFLICT, "STUDY_CHANGED");
        var price = body.price();
        var time = body.time();
        // A retry never replaces the first completed pair.
        int inserted = db.sql("""
                INSERT INTO recommendation_study(customer_id, protocol, arm,
                    price_choice, price_reason, price_clarity, price_satisfaction,
                    time_choice, time_reason, time_clarity, time_satisfaction)
                VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (customer_id) DO NOTHING
                """).params(customer, body.protocol(), body.arm(),
                        price.choice(), price.reason().name(), price.clarity(), price.satisfaction(),
                        time.choice(), time.reason().name(), time.clarity(), time.satisfaction()).update();
        if (inserted == 0) throw new ResponseStatusException(CONFLICT, "STUDY_ALREADY_SUBMITTED");
        return new Status(1, body.arm(), true);
    }

    public Status withdraw(UUID customer) {
        db.sql("DELETE FROM recommendation_study WHERE customer_id = ?").param(customer).update();
        return new Status(1, arm(customer), false);
    }

    public List<Metrics> summary() {
        return db.sql("""
                WITH answers AS (
                  SELECT arm, arm IN (0,1) AS explained, true AS price_case, price_choice AS choice,
                         price_reason = 'PRICE' AS correct, price_clarity AS clarity, price_satisfaction AS satisfaction
                  FROM recommendation_study WHERE protocol = 1
                  UNION ALL
                  SELECT arm, arm IN (2,3), false, time_choice, time_reason = 'TIME', time_clarity, time_satisfaction
                  FROM recommendation_study WHERE protocol = 1
                )
                SELECT explained, count(*), count(*) FILTER (WHERE price_case), count(*) FILTER (WHERE arm IN (0,3)),
                       round(avg(correct::int)*100,2), round(avg((choice = 1)::int)*100,2),
                       round(avg((choice = 0)::int)*100,2), round(avg(clarity),2), round(avg(satisfaction),2)
                FROM answers GROUP BY explained ORDER BY explained
                """).query((rs, n) -> new Metrics(rs.getBoolean(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
                        rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8),
                        rs.getBigDecimal(9))).list();
    }
}
