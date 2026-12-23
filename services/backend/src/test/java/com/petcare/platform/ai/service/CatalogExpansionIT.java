package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.integration.IntegrationTestBase;
import com.petcare.platform.servicecatalog.domain.CareService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static com.petcare.platform.servicecatalog.domain.CareService.catalogId;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

// Run separately with -Dtest=CatalogExpansionIT so the shared unit-test catalog stays unchanged.
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CatalogExpansionIT extends IntegrationTestBase {
    private static final Path ROOT = Path.of("../..").toAbsolutePath().normalize();
    private static final String API = "/api/v1/ai/recommendations";
    private static LocalRecommendationEngine engine;
    @Autowired RecommendationService service;
    @Autowired TransactionTemplate transactions;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @LocalServerPort int port;

    @DynamicPropertySource
    static void engine(DynamicPropertyRegistry registry) throws IOException {
        engine = new LocalRecommendationEngine();
        registry.add("app.ai.recommendation-url", () -> engine.url);
        registry.add("app.internal.api-key", () -> engine.key);
        registry.add("app.ai.recommendation.adaptive-enabled", () -> true);
    }

    @AfterAll static void stop() throws IOException { if (engine != null) engine.close(); }

    private void seed() throws IOException {
        String sql = Files.readString(ROOT.resolve("infrastructure/postgres/seed_catalog_dev.sql"));
        jdbc.execute((ConnectionCallback<Void>) con -> {
            try (var statement = con.createStatement()) {
                statement.execute("SET petcare.catalog_dev='on'");
                try { statement.execute(sql); }
                finally { statement.execute("RESET petcare.catalog_dev"); }
            }
            return null;
        });
    }

    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }

    @Test @Order(1) void cleanSeedAndRepeat() throws Exception {
        assertThat(count("services")).isEqualTo(16);
        var sql=Files.readString(ROOT.resolve("infrastructure/postgres/seed_catalog_dev.sql"));
        assertThatThrownBy(() -> jdbc.execute(sql)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("explicit opt-in");
        assertThat(count("services")).isEqualTo(16);
        seed();
        assertThat(count("services")).isEqualTo(31);
        assertThat(count("service_components")).isEqualTo(45);
        assertThat(count("staff_skills")).isZero();
        seed();
        assertThat(count("services")).isEqualTo(31);
        assertThat(count("service_components")).isEqualTo(45);
        List<List<Integer>> parts = List.of(List.of(17,21),List.of(1,9,10),List.of(13,9),List.of(21,22,10),
                List.of(1,24),List.of(1,23),List.of(19,20));
        for (int i=0; i<parts.size(); i++) {
            assertThat(jdbc.queryForList("select component_service_id from service_components where combo_service_id=?",
                    UUID.class,catalogId(25+i))).containsExactlyInAnyOrderElementsOf(parts.get(i).stream().map(CareService::catalogId).toList());
        }
    }

    @Test @Order(2) void editedDataAndLateConflictRollBack() throws Exception {
        var s = newScenario("STAFF");
        jdbc.update("update services set base_price=123456 where id=?",catalogId(26));
        jdbc.update("update services set description='custom' where id=?",catalogId(1));
        seed();
        assertThat(jdbc.queryForObject("select base_price from services where id=?",Integer.class,catalogId(26))).isEqualTo(123456);
        assertThat(jdbc.queryForObject("select description from services where id=?",String.class,catalogId(1))).isEqualTo("custom");
        assertThat(count("staff_skills")).isOne();
        jdbc.update("delete from service_components where combo_service_id in (?,?)",catalogId(26),catalogId(31));
        jdbc.update("delete from services where id=?",catalogId(26));
        assertThatThrownBy(this::seed).isInstanceOf(DataAccessException.class).hasMessageContaining("differs");
        assertThat(jdbc.queryForObject("select count(*) from services where id=?",Integer.class,catalogId(26))).isZero();
        jdbc.update("delete from services where id=?",catalogId(31));
        jdbc.update("update services set name='Combo tỉa mặt và vệ sinh quanh mắt' where id=?",s.serviceId());
        assertThatThrownBy(this::seed).isInstanceOf(DataAccessException.class).hasMessageContaining("duplicate package");
        jdbc.update("update services set name='Kham tong quat',is_active=false where id=?",s.serviceId());
        seed();
        assertThat(count("recommendation_preferences")).isZero();
    }

    @Test @Order(3) void httpConflictContractAndSnapshots() throws Exception {
        seed();
        var customer=newUser("CUSTOMER");
        var pet=createPet(customer.token());
        var needs=List.of(catalogId(1),catalogId(9),catalogId(10));
        var request = new Recommendation.Request(pet,needs,java.math.BigDecimal.valueOf(400000),120);
        var catalog=transactions.execute(status -> service.catalog(customer.id(), request));
        assertThat(catalog.services()).hasSize(30);
        MAPPER.writeValue(Path.of("target/catalog42.json").toFile(),catalog.services());
        assertThat(send(GET,"/api/v1/services/management",customer.token(),null).getStatusCode().value()).isEqualTo(403);
        for (var pair : List.of(List.of(4,10), List.of(5,11), List.of(1,17),List.of(1,18),List.of(17,18))) {
            var ids=pair.stream().map(CareService::catalogId).toList();
            var error=send(POST,API,customer.token(),Map.of("petId",pet,"serviceIds",ids));
            assertThat(error.getStatusCode().value()).as(error.getBody()).isEqualTo(422);
            assertThat(error.getBody()).contains("trùng công việc");
        }
        for (var pair : List.of(List.of(1,21),List.of(18,10),List.of(17,9))) {
            var result=send(POST,API,customer.token(),Map.of("petId",pet,"serviceIds",pair.stream().map(CareService::catalogId).toList()));
            assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
        }
        var payload=Map.of("petId",pet,"serviceIds",needs,"budget",400000,"maxDurationMinutes",120,"requestId","catalog-42-retry");
        var before=send(POST,API,customer.token(),payload);
        assertThat(before.getStatusCode().value()).as(before.getBody()).isEqualTo(200);
        jdbc.update("update services set base_price=245000 where id=?",catalogId(26));
        assertThat(json(send(POST,API,customer.token(),payload)).path("data")).isEqualTo(json(before).path("data"));
        jdbc.update("update services set base_price=240000 where id=?",catalogId(26));
        var other=newUser("CUSTOMER");
        assertThat(send(POST,API,other.token(),payload).getStatusCode().value()).isEqualTo(404);
    }

    @Test @Order(8) void filteredOptionsAndNegation() throws Exception {
        seed();
        var user = newUser("CUSTOMER");
        var pet = createPet(user.token());
        var needs = List.of(catalogId(1), catalogId(9));
        var payload = new HashMap<String,Object>(Map.of("petId", pet, "serviceIds", needs, "budget", 400000,
                "maxDurationMinutes", 120, "requestId", "scope-check", "selection", Map.of("scope", "EXACT")));
        var response = send(POST, API, user.token(), payload);
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        var plans = json(response).at("/data/recommendations");
        assertThat(plans).hasSize(1);
        assertThat(plans.at("/0/totalPrice").intValue()).isEqualTo(250000);
        assertThat(plans.at("/0/extraServices").size()).isZero();
        payload.remove("selection");
        assertThat(send(POST, API, user.token(), payload).getStatusCode().value()).isEqualTo(409);
        payload.put("selection", Map.of("excludedServiceIds", List.of(catalogId(4))));
        payload.put("requestId","exclude-nails");
        var options = json(send(POST, API, user.token(), payload)).at("/data/recommendations");
        assertThat(options.size()).isPositive();
        assertThat(options.toString()).doesNotContain("móng");
        var url = "/api/v1/ai/booking-chat";
        var message = send(POST, url, user.token(), Map.of("requestId", "negation", "action", "MESSAGE",
                "message", "Tắm và vệ sinh tai, không cắt lông, 400k, tối đa 120 phút"));
        var reply = json(message).path("data");
        assertThat(reply.path("choices").size()).as(message.getBody()).isPositive();
        assertThat(reply.at("/choices/0/action").asText()).as(message.getBody()).isEqualTo("PLAN");
        assertThat(reply.path("choices").toString()).doesNotContain("Cắt tỉa tạo kiểu");
        assertThat(reply.path("answer").asText()).contains("Đặt lẻ đúng nhu cầu");
        for (var text : List.of("Gợi ý lại, chỉ đúng nhu cầu", "Gợi ý lại, chỉ đặt lẻ", "Gợi ý lại, xem cả combo")) {
            var next = send(POST, url, user.token(), Map.of("requestId", UUID.randomUUID(), "action", "MESSAGE",
                    "conversationId", reply.path("conversationId").asText(), "revision", reply.path("revision").asLong(),
                    "message", text));
            reply = json(next).path("data");
            assertThat(reply.at("/choices/0/action").asText()).as(next.getBody()).isEqualTo("PLAN");
            assertThat(reply.path("choices").toString()).doesNotContain("Cắt tỉa tạo kiểu");
            if (!text.contains("combo")) assertThat(reply.path("choices").size()).isOne();
        }
    }

    private com.fasterxml.jackson.databind.JsonNode chat(String token, com.fasterxml.jackson.databind.JsonNode last, String text) {
        var body = new HashMap<String,Object>();
        body.put("requestId", UUID.randomUUID());
        if (last != null) {
            body.put("conversationId", last.path("conversationId").asText());
            body.put("revision", last.path("revision").asLong());
        }
        if (text != null) {
            body.put("action", "MESSAGE");
            body.put("message", text);
        } else {
            var card = last.at("/choices/0");
            body.put("action","PLAN");
            body.put("choiceId",card.path("id").asText());
            body.put("recommendationId",card.path("recommendationId").asText());
            body.put("optionId",card.path("optionId").asText());
        }
        var result = send(POST, "/api/v1/ai/booking-chat", token, body);
        assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
        return json(result).path("data");
    }

    @Test @Order(10) void informalMessagesAndSwitchingPetsKeepOnlyRequestedContext() throws Exception {
        seed();
        var user = newUser("CUSTOMER");
        var token = user.token();
        var mimi = createPet(token);
        var other = createPet(token);
        jdbc.update("update pets set name='Bông' where id=?",other);
        var ask = chat(token,null,"Chiều mai tôi muốn tắm và cắt móng cho Mimi, ngân sách 300.000 đồng, có nhân viên nào rảnh không?");
        assertThat(ask.path("petId").asText()).isEqualTo(mimi.toString());
        assertThat(ask.at("/choices/0/availability/staffCount").asInt(-1)).as(ask.path("answer").asText()).isZero();
        var edit = chat(token,ask,"Thay cắt mogn bằng vs tai");
        assertThat(edit.at("/choices/0/availability/date")).isEqualTo(ask.at("/choices/0/availability/date"));
        assertThat(edit.path("choices").toString()).doesNotContain("móng");
        var follow = chat(token,edit,"Còn bé Bông thì sao?");
        assertThat(follow.at("/choices/0/action").asText()).as(follow.path("answer").asText()).isEqualTo("PLAN");
        assertThat(follow.path("petId").asText()).isEqualTo(other.toString());
        assertThat(follow.at("/choices/0/availability/date")).isEqualTo(ask.at("/choices/0/availability/date"));
        assertThat(follow.path("choices").toString()).doesNotContain("móng");
        var request = UUID.fromString(follow.at("/choices/0/recommendationId").asText());
        assertThat(jdbc.queryForObject("select budget from recommendation_requests where id=? and pet_id=?",Integer.class,request,other)).isEqualTo(300000);
        var askForPet = chat(token,follow,"Đổi bé");
        assertThat(askForPet.at("/choices/0/action").asText()).isEqualTo("PET");
        assertThat(askForPet.path("choices")).hasSize(2);
        var select = chat(token,null,"Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, 400k, ưu tiên nhanh nhất");
        assertThat(select.at("/choices/0/action").asText()).isEqualTo("PET");
        var choose = send(POST, "/api/v1/ai/booking-chat", token, Map.of("requestId", UUID.randomUUID(),
                "conversationId",select.path("conversationId").asText(),"revision",select.path("revision").asLong(),
                "choiceId",mimi,"action","PET"));
        var first = json(choose).path("data");
        assertThat(first.at("/choices/0/label").asText()).as(choose.getBody()).contains("Combo tắm, tai và móng");
        assertThat(first.at("/choices/0/personalizationReason").asText()).contains("ngắn nhất");
        var normal = chat(token,first,"Gợi ý lại");
        assertThat(normal.at("/choices/0/label").asText()).isEqualTo("Combo cơ bản");
        assertThat(count("recommendation_preferences")).isZero();
        assertThat(count("bookings")).isZero();
    }

    @Test @Order(9) void previewsFollowTheRequestAndAreRecheckedOnSelection() throws Exception {
        seed();
        var s = newScenario("STAFF");
        String token = s.customer().token();
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),catalogId(26));
        var query = "Chiều mai gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, 400k, ưu tiên nhanh nhất";
        var late = chat(token,null,query);
        assertThat(late.at("/choices/0/label").asText()).as(late.path("answer").asText()).contains("Combo tắm, tai và móng");
        assertThat(late.at("/choices/0/availability/staffCount").asInt(-1)).isZero();
        var stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean previous = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        com.fasterxml.jackson.databind.JsonNode early;
        try {
            early = chat(token,late,"Đổi sang sáng mai, ưu tiên nhanh nhất");
            System.out.printf("Preview SQL statements: %d, queries: %d%n",
                    stats.getPrepareStatementCount(), stats.getQueryExecutionCount());
            assertThat(early.path("choices")).hasSize(3);
            assertThat(stats.getPrepareStatementCount()).as("three plans with one schedule lookup").isLessThan(25);
        } finally {
            stats.setStatisticsEnabled(previous);
        }
        var preview = early.at("/choices/0/availability");
        assertThat(preview.path("staffCount").asInt()).as(early.path("answer").asText()).isOne();
        assertThat(preview.path("staffName").asText()).isNotBlank();
        assertThat(preview.path("date").asText()).isEqualTo(s.date().toString());
        assertThat(preview.path("earliest").asText()).contains("T08:00");
        assertThat(early.at("/choices/1/availability/staffCount").asInt(-1)).isZero();
        assertThat(early.path("slots")).isEmpty();
        assertThat(early.path("draft").isNull() || early.path("draft").isMissingNode()).isTrue();
        assertThat(count("recommendation_preferences")).isZero();
        assertThat(count("recommendation_feedback")).isZero();
        assertThat(count("bookings")).isZero();
        jdbc.update("delete from staff_skills where staff_id=? and service_id=?", s.staffId(), catalogId(26));
        var selected = chat(token,early,null);
        assertThat(selected.path("stage").asText()).isEqualTo("SLOT");
        assertThat(selected.path("slots")).isEmpty();
        assertThat(count("bookings")).isZero();
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),catalogId(26));
        var current = chat(token, null, query.replace("Chiều", "Sáng"));
        var options = chat(token,current,null);
        assertThat(options.at("/slots/0/startTime").asText()).isEqualTo(preview.path("earliest").asText());
        assertThat(options.at("/slots/0/staffName").asText()).isEqualTo(preview.path("staffName").asText());
        assertThat(count("bookings")).isZero();
    }

    @Test @Order(5) void chatPreservesTheRequestedScope() throws Exception {
        seed();
        var user = newUser("CUSTOMER");
        createPet(user.token());
        for (var query : List.of("Đặt Fresh Care", "Tắm và sấy cho chó", "Tôi muốn chăm sóc bàn chân",
                "Tôi không muốn tắm nhanh", "Gợi ý tắm, vệ sinh tai và cắt móng")) {
            var result = send(POST, "/api/v1/ai/booking-chat",user.token(),
                    Map.of("requestId", UUID.randomUUID(), "action", "MESSAGE", "message", query));
            assertThat(result.getStatusCode().value()).as(result.getBody()).isEqualTo(200);
            var reply = json(result).path("data");
            if (query.contains("Fresh Care")) {
                assertThat(reply.at("/choices/0/id").asText()).isEqualTo(catalogId(26).toString());
            } else {
                assertThat(reply.path("answer").asText()).as(query).containsAnyOf("Bạn muốn chọn", "chưa đổi lựa chọn");
                assertThat(reply.path("choices").size()).isZero();
            }
        }
        assertThat(count("recommendation_requests")).isZero();
    }

    private Scenario webScenario(boolean explain) throws Exception {
        seed();
        var s = newScenario("STAFF");
        jdbc.update("update services set is_active=false where name='Kham tong quat'");
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),catalogId(26));
        var log = explain ? "target/explanation-browser.log" : "target/catalog42-browser.log";
        var runner=new ProcessBuilder("node","tests/catalog.browser.mjs").directory(ROOT.resolve("web").toFile())
                .redirectErrorStream(true).redirectOutput(Path.of(log).toFile());
        if (explain) runner.command().add("--explain");
        runner.environment().put("PETCARE_TEST_BACKEND","http://127.0.0.1:"+port);
        runner.environment().put("CATALOG_CUSTOMER",s.customer().email());
        runner.environment().put("CATALOG_ADMIN",s.admin().email());
        runner.environment().put("CATALOG_PASS",PASSWORD);
        var process=runner.start();
        try {
            assertThat(process.waitFor(150, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as("See " + log).isZero();
        } finally { if (process.isAlive()) process.destroyForcibly(); }
        return s;
    }

    @Test @Order(7) void explainFourRevisions() throws Exception {
        var s = webScenario(true);
        var summaries = Files.readAllLines(Path.of("target/explanation-browser.log")).stream()
                .filter(line -> line.startsWith("LEARNING ")).toList();
        assertThat(summaries).hasSize(3);
        var rows = jdbc.queryForList("select * from recommendation_feedback where pet_id=? order by profile_revision", s.petId());
        assertThat(rows).hasSize(3);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var result = MAPPER.readTree(summaries.get(i).substring("LEARNING ".length()));
            assertThat(result.path("recommendationId").asText()).isEqualTo(row.get("recommendation_id").toString());
            assertThat(result.path("optionId").asText()).isEqualTo(row.get("option_id").toString());
            var summary = result.path("learningSummary");
            assertThat(summary.path("previousRevision").asInt(-1)).isEqualTo(i);
            assertThat(summary.path("currentRevision").asLong()).isEqualTo(row.get("profile_revision"));
            for (var key : List.of("price", "duration", "history")) {
                for (var phase : List.of("before", "after")) {
                    var value = (java.math.BigDecimal) row.get(phase + "_" + key);
                    assertThat(value).isEqualByComparingTo(summary.path(key).path(phase).asText());
                    assertThat(value.movePointRight(2).setScale(2, java.math.RoundingMode.HALF_UP))
                            .isEqualByComparingTo(summary.path(key).path(phase + "Percent").decimalValue());
                }
            }
        }
        assertThat(count("recommendation_requests")).isEqualTo(4);
        assertThat(count("recommendation_options")).isEqualTo(12);
        assertThat(count("recommendation_options where selected_at is not null")).isEqualTo(3);
        assertThat(count("recommendation_preferences where feedback_count=3")).isOne();
        for (var table : List.of("bookings", "booking_payment_receipts", "booking_payment_refunds"))
            assertThat(count(table)).isZero();
    }

    @Test @Order(6) void webFreshCare() throws Exception {
        var s = webScenario(false);
        var profile=jdbc.queryForMap("select w_price,w_duration,w_history,feedback_count from recommendation_preferences where pet_id=?",s.petId());
        assertThat(profile.get("feedback_count")).isEqualTo(1L);
        assertThat((java.math.BigDecimal)profile.get("w_price")).isEqualByComparingTo("0.525");
        assertThat((java.math.BigDecimal)profile.get("w_duration")).isEqualByComparingTo("0.325");
        assertThat((java.math.BigDecimal)profile.get("w_history")).isEqualByComparingTo("0.150");
        assertThat(count("recommendation_feedback")).isOne();
        assertThat(count("bookings")).isZero();
        var details=jdbc.queryForList("""
                select r.model_version,r.ranking_mode,r.candidate_count,r.min_price,r.min_duration,
                r.budget,r.max_duration_minutes,r.priority,r.service_ids::text,o.generated_rank,o.service_ids::text as items,
                o.total_price,o.duration_minutes,o.score,o.selected_at is not null as selected
                from recommendation_requests r join recommendation_options o on o.recommendation_id=r.id
                where r.pet_id=? and r.source='CHAT_RULE' order by r.generated_at,o.generated_rank
                """,s.petId());
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/catalog42-trace.json").toFile(),
                Map.of("profile",profile,"results",details));
        assertThat(details).hasSize(6);
        assertThat(details.getFirst().get("ranking_mode")).isEqualTo("COLD_START");
        assertThat(details.get(3).get("ranking_mode")).isEqualTo("ADAPTIVE");
        assertThat(details).allMatch(r -> ((Number)r.get("candidate_count")).intValue()==10);
        assertThat(details.getFirst().get("items").toString()).contains(catalogId(6).toString());
        assertThat(details.get(3).get("items").toString()).contains(catalogId(26).toString());
        assertThat(details).allMatch(r -> r.get("priority")==null && ((Number)r.get("max_duration_minutes")).intValue()==120
                && ((Number)r.get("budget")).intValue()==400000);
        var second=createPet(s.customer().token());
        var check=send(POST,API,s.customer().token(),Map.of("petId",second,"serviceIds",List.of(catalogId(1),catalogId(9),catalogId(10)),
                "budget",400000,"maxDurationMinutes",120));
        assertThat(json(check).at("/data/rankingMode").asText()).isEqualTo("COLD_START");
        assertThat(count("recommendation_preferences")).isOne();
    }

    @Test @Order(4) void bookingSkillsAndAdminValidation() throws Exception {
        seed();
        var s=newScenario("STAFF");
        var serviceId=catalogId(26);
        var slots="/api/v1/schedules/slots/available?date="+s.date()+"&serviceId="+serviceId+"&staffId="+s.staffId();
        var unavailable=send(GET,slots,s.customer().token(),null);
        assertThat(unavailable.getStatusCode().value()).as(unavailable.getBody()).isEqualTo(200);
        assertThat(json(unavailable).at("/data/staff").isArray()).isTrue();
        assertThat(json(unavailable).at("/data/staff").size()).isZero();
        var path="/api/v1/services/"+serviceId;
        var update=send(PUT,path,s.admin().token(),Map.of("name","Duplicate","basePrice",200000,"durationMinutes",60,
                "categoryId","ca4e0000-0000-4000-8000-000000000002","includedServiceIds",List.of(catalogId(17),catalogId(1))));
        assertThat(update.getStatusCode().value()).as(update.getBody()).isEqualTo(422);
        assertThat(update.getBody()).contains("trùng công việc");
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),serviceId);
        var available=send(GET,slots,s.customer().token(),null);
        assertThat(json(available).at("/data/staff/0/slots").size()).as(available.getBody()).isPositive();
        var item=Map.of("serviceId",serviceId,"timeSlotId",s.slotIds().getFirst());
        for (int n : List.of(1,17,18,4,10,25)) {
            var conflict=send(POST,"/api/v1/bookings",s.customer().token(),Map.of("petId",s.petId(),"schedulingMode","SEQUENTIAL",
                    "items",List.of(item,Map.of("serviceId",catalogId(n),"timeSlotId",s.slotIds().getFirst()))));
            assertThat(conflict.getStatusCode().value()).as(conflict.getBody()).isEqualTo(422);
            assertThat(conflict.getBody()).contains("trùng công việc");
        }
        var booked=send(POST,"/api/v1/bookings",s.customer().token(),Map.of("petId",s.petId(),"schedulingMode","SEQUENTIAL","items",List.of(item)));
        assertThat(booked.getStatusCode().is2xxSuccessful()).as(booked.getBody()).isTrue();
        assertThat(json(booked).at("/data/totalAmount").decimalValue()).isEqualByComparingTo("240000");
        seed();
        assertThat(count("booking_items")).isOne();
        assertThat(jdbc.queryForObject("select unit_price from booking_items",Integer.class)).isEqualTo(240000);
    }
}
