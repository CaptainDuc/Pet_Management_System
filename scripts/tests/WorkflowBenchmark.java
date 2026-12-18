package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.PetCareApplication;
import com.petcare.platform.ai.domain.RecommendationPreference.*;
import com.petcare.platform.ai.dto.Recommendation.Request;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.File;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Standalone evaluation helper. Never uses an existing database or a production endpoint. */
public class WorkflowBenchmark {
    public static void main(String[] args) throws Exception {
        try (var pg = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")).withInitScript("init-test.sql");
             var mq = new RabbitMQContainer("rabbitmq:3.13-alpine")
                     .withEnv("RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS", "+S 2:2")) {
            pg.start();
            mq.start();
            try (var app = SpringApplication.run(PetCareApplication.class,
                    "--spring.datasource.url=" + pg.getJdbcUrl(), "--spring.datasource.username=" + pg.getUsername(),
                    "--spring.datasource.password=" + pg.getPassword(), "--spring.cache.type=none",
                    "--spring.rabbitmq.host=" + mq.getHost(), "--spring.rabbitmq.port=" + mq.getAmqpPort(),
                    "--spring.rabbitmq.username=" + mq.getAdminUsername(), "--spring.rabbitmq.password=" + mq.getAdminPassword(),
                    "--app.ai.recommendation-url=http://127.0.0.1:" + Integer.parseInt(args[0]),
                    "--app.ai.agent-enabled=false", "--app.ai.recommendation.adaptive-enabled=true",
                    "--server.port=0", "--server.address=127.0.0.1", "--logging.level.root=WARN",
                    "--logging.level.com.petcare.platform=WARN");
                 var out = new PrintWriter(args[2], "UTF-8")) {
                var db = app.getBean(JdbcTemplate.class);
                try (var connection = db.getDataSource().getConnection()) {
                    if (!connection.getMetaData().getURL().equals(pg.getJdbcUrl())) throw new IllegalStateException("Isolation");
                }
                var flow = app.getBean(RecommendationWorkflow.class);
                var customer = db.queryForObject("INSERT INTO users(email,password,full_name) VALUES " +
                        "('benchmark@example.test','unused','Test') RETURNING id", UUID.class);
                UUID[] pets = {UUID.randomUUID(), UUID.randomUUID()};
                for (var pet : pets) db.update("INSERT INTO pets(id,owner_id,name,species) VALUES (?,?,'Mimi','CAT')", pet, customer);
                var weights = Weights.defaults();
                for (int j = 0; j < 10; j++)
                    weights = PreferenceCalculator.update(weights, List.of(Criterion.SHORT_DURATION), PreferenceCalculator.DEFAULT_ALPHA);
                db.update("INSERT INTO recommendation_preferences(customer_id,pet_id,w_price,w_duration,w_history,feedback_count) " +
                        "VALUES (?,?,?,?,?,10)", customer, pets[1], weights.wPrice(), weights.wDuration(), weights.wHistory());
                db.update("UPDATE services SET is_active=false");
                int loaded = 0;
                for (JsonNode input : new ObjectMapper().readTree(new File(args[1])).get("performance")) {
                    var catalog = input.get("catalog");
                    for (int i = loaded; i < catalog.size(); i++) {
                        var s = catalog.get(i);
                        var id = UUID.fromString(s.get("id").asText());
                        db.update("INSERT INTO services(id,name,base_price,duration_minutes) VALUES (?,?,?,?)",
                                id, s.get("name").asText(), s.get("price").asInt(), s.get("durationMinutes").asInt());
                        for (var child : s.get("includedServiceIds"))
                            db.update("INSERT INTO service_components VALUES (?,?)", id, UUID.fromString(child.asText()));
                    }
                    loaded = catalog.size();
                    var needs = List.of(UUID.fromString(input.at("/serviceIds/0").asText()));
                    for (int n = -10; n < 100; n++) {
                        for (int k = 0; k < 2; k++) {
                            int index = (k + n) & 1;
                            var request = new Request(pets[index], needs, BigDecimal.valueOf(input.get("budget").asInt()),
                                    input.get("maxDurationMinutes").asInt(), UUID.randomUUID().toString(), null);
                            long before = System.nanoTime();
                            var result = flow.recommend(customer, request);
                            long elapsed = System.nanoTime() - before;
                            if (!result.modelVersion().equals(index == 0 ? "knowledge-based-v1" : "adaptive-v2")
                                    || result.recommendations().size() != 3 || result.priorityApplied())
                                throw new AssertionError("Unexpected Java routing");
                            if (n >= 0) out.println(loaded + "," + result.candidateCount() + ",V" + (index+1) + "," + n + "," + elapsed);
                        }
                    }
                    out.flush();
                    System.out.println("Workflow complete " + loaded);
                }
            }
        }
    }
}
