package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.integration.IntegrationTestBase;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;

import static com.petcare.platform.servicecatalog.domain.CareService.catalogId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.http.HttpMethod.*;

// Explicit invocation in a separate JVM. All credentials and writes belong to Testcontainers.
class CrossPlatformIT extends IntegrationTestBase {
    private static final Path ROOT = Path.of("../..").toAbsolutePath().normalize();
    private static final String RECS = "/api/v1/ai/recommendations";
    private static final String CHAT = "/api/v1/ai/booking-chat";
    private static final String QUESTION = "Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút";
    private static LocalRecommendationEngine engine;
    @LocalServerPort int port;
    @SpyBean RecommendationProperties properties;

    @DynamicPropertySource static void configure(DynamicPropertyRegistry registry) throws IOException {
        engine = new LocalRecommendationEngine();
        registry.add("app.ai.recommendation-url", () -> engine.url);
        registry.add("app.internal.api-key", () -> engine.key);
        registry.add("app.ai.recommendation.adaptive-enabled", () -> true);
    }
    @AfterAll static void stop() throws IOException { if (engine != null) engine.close(); }

    @BeforeEach void seed() throws IOException {
        var sql = Files.readString(ROOT.resolve("infrastructure/postgres/seed_catalog_dev.sql"));
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (var stmt = c.createStatement()) {
                stmt.execute("SET petcare.catalog_dev='on'");
                try { stmt.execute(sql); } finally { stmt.execute("RESET petcare.catalog_dev"); }
            }
            return null;
        });
    }

    private int count(UUID pet) {
        return jdbc.queryForObject("select coalesce(sum(feedback_count),0) from recommendation_preferences where pet_id=?", Integer.class, pet);
    }

    private Scenario fixture() {
        var s = newScenario("STAFF");
        jdbc.update("update services set is_active=false where name='Kham tong quat'");
        return s;
    }

    private void runClient(Scenario s, String name, List<String> command, int timeout) throws Exception {
        var builder = new ProcessBuilder(command).directory(ROOT.toFile()).redirectErrorStream(true)
                .redirectOutput(Path.of("target/" + name + ".log").toFile());
        var env = builder.environment();
        env.put("PETCARE_TEST_BACKEND","http://127.0.0.1:" + port);
        if (name.equals("original-browser")) {
            builder.directory(ROOT.resolve("web").toFile());
            env.put("PETCARE_TEST_LOGIN","browser@example.test");
            env.put("PETCARE_TEST_PASSWORD",PASSWORD);
        }
        env.put("CATALOG_CUSTOMER", s.customer().email());
        env.put("CATALOG_ADMIN", s.admin().email());
        env.put("CATALOG_PASS", PASSWORD);
        env.put("CATALOG_SECOND", newUser("CUSTOMER").email());
        env.put("CATALOG_DATE", s.date().toString());
        var client = builder.start();
        try {
            assertThat(client.waitFor(timeout,TimeUnit.SECONDS)).isTrue();
            assertThat(client.exitValue()).as("See target/%s.log",name).isZero();
        } finally { if (client.isAlive()) client.destroyForcibly(); }
    }

    @Test void originalWebIntegration() throws Exception {
        var s = fixture();
        jdbc.update("update users set email='browser@example.test' where id=?",s.customer().id());
        var add = "insert into services(name,base_price,duration_minutes) values (?,?,?) returning id";
        var a = jdbc.queryForObject(add,UUID.class,"Dưỡng mượt",100000,60);
        var b = jdbc.queryForObject(add,UUID.class,"Gói siêu tốc",140000,30);
        var extra = jdbc.queryForObject(add,UUID.class,"Ủ mềm",50000,15);
        try {
            jdbc.update("insert into service_components values (?,?),(?,?)",b,a,b,extra);
            runClient(s,"original-browser",List.of("node","--test","--test-reporter=tap",
                    "--test-name-pattern=Spring","tests/recommendation.browser.mjs"),180);
            assertThat(count(s.petId())).isOne();
        } finally {
            jdbc.update("delete from service_components where combo_service_id=?",b);
            jdbc.update("delete from services where id in (?,?,?)",a,b,extra);
        }
    }

    @Test void bothDirectionsAndAdmin() throws Exception {
        var s = fixture();
        runClient(s, "cross43", List.of("node","web/tests/cross-platform.browser.mjs"), 220);
        verifyLearning(s, "cross43");
    }

    @Test void webAndAndroidRoundTrip() throws Exception {
        Assumptions.assumeTrue("emulator-5572".equals(System.getenv("PETCARE_EMULATOR")));
        var s = fixture();
        runClient(s, "android-cross43", List.of("node","web/tests/cross-platform.browser.mjs","--android"), 420);
        verifyLearning(s, "android-cross43");
    }

    private void verifyLearning(Scenario s, String name) throws IOException {
        var rows = jdbc.queryForList("""
                select r.id as recommendation_id,o.id as option_id,r.model_version,r.ranking_mode,r.profile_revision,
                       r.w_price,r.w_duration,r.w_history,r.candidate_count,r.min_price,r.min_duration,
                       r.budget,r.max_duration_minutes,r.service_ids::text as needs,o.offered_rank,
                       r.generated_at::text,o.displayed_at::text,o.selected_at::text,
                       o.generated_rank,o.service_ids::text as items,o.total_price,o.duration_minutes,o.score,
                       o.displayed_at is not null as displayed,o.selected_at is not null as selected
                from recommendation_requests r join recommendation_options o on o.recommendation_id=r.id
                where r.pet_id=? and r.priority is null order by r.generated_at,o.generated_rank
                """,s.petId());
        assertThat(rows).hasSize(12);
        assertThat(rows).extracting(r -> r.get("option_id")).doesNotHaveDuplicates();
        assertThat(rows.stream().map(r -> r.get("recommendation_id")).distinct().count()).isEqualTo(4);
        assertThat(rows.get(9).get("items").toString()).contains(catalogId(6).toString());
        assertThat(rows.get(10).get("items").toString()).contains(catalogId(26).toString());
        assertThat(rows.getFirst().get("ranking_mode")).isEqualTo("COLD_START");
        assertThat(rows.get(3)).containsEntry("ranking_mode","ADAPTIVE").containsEntry("profile_revision",1L)
                .containsEntry("displayed",true).containsEntry("selected",true);
        assertThat(rows.get(3).get("items").toString()).contains(catalogId(26).toString());
        assertThat(rows.get(6)).containsEntry("ranking_mode","ADAPTIVE").containsEntry("profile_revision",2L);
        // The small advantage over S06 survives the second feedback (86.175 vs 86.05).
        assertThat(rows.get(6).get("items").toString()).contains(catalogId(26).toString());
        var feedback = jdbc.queryForList("""
                select f.recommendation_id,f.option_id,f.profile_revision,f.reasons::text,f.alpha,
                       f.before_price,f.before_duration,f.before_history,f.after_price,f.after_duration,f.after_history,
                       f.created_at::text, (r.generated_at <= o.selected_at and o.selected_at <= f.created_at
                       and f.created_at < o.selected_at + interval '24 hours'
                       and f.created_at <= (select min(generated_at) from recommendation_requests
                           where pet_id=r.pet_id and profile_revision=f.profile_revision)) as time_ok
                from recommendation_feedback f join recommendation_requests r on r.id=f.recommendation_id
                join recommendation_options o on o.id=f.option_id where f.pet_id=? order by f.profile_revision
                """,s.petId());
        assertThat(feedback).hasSize(3);
        assertThat(feedback.getFirst().get("reasons").toString()).contains("SHORT_DURATION");
        assertThat(feedback.getLast().get("reasons").toString()).contains("LOW_PRICE");
        for (int i = 1; i <= 3; i++) {
            var learned = feedback.get(i-1);
            var picked = rows.get(i == 1 ? 1 : (i-1)*3);
            assertThat(learned).containsEntry("time_ok",true).containsEntry("profile_revision",(long)i)
                    .containsEntry("recommendation_id",picked.get("recommendation_id"))
                    .containsEntry("option_id",picked.get("option_id"))
                    .containsEntry("reasons",i == 1 ? "{SHORT_DURATION}" : "{LOW_PRICE}");
            assertThat(rows.get(i*3)).containsEntry("profile_revision",(long)i);
            for (String dim : List.of("price","duration","history"))
                assertThat(rows.get(i*3).get("w_"+dim)).isEqualTo(learned.get("after_"+dim));
            double last = 101;
            for (var r : rows.subList(i*3,i*3+3)) {
                double score = 40 + 60 * (((Number)r.get("w_price")).doubleValue()*((Number)r.get("min_price")).doubleValue() / ((Number)r.get("total_price")).doubleValue()
                        + ((Number)r.get("w_duration")).doubleValue()*((Number)r.get("min_duration")).doubleValue() / ((Number)r.get("duration_minutes")).doubleValue());
                assertThat(score).isLessThanOrEqualTo(last);
                assertThat(Math.abs(score-((Number)r.get("score")).doubleValue())).isLessThanOrEqualTo(0.005001);
                last = score;
            }
        }
        var lastFeedback = feedback.getLast();
        var path = RECS+"/"+lastFeedback.get("recommendation_id")+"/feedback";
        var body = Map.of("optionId",lastFeedback.get("option_id"),"reasons",List.of("LOW_PRICE"));
        int retry = send(POST,path,s.customer().token(),body).getStatusCode().value();
        int denied = send(POST,path,newUser("CUSTOMER").token(),body).getStatusCode().value();
        assertThat(retry).isEqualTo(200);
        assertThat(denied).isEqualTo(404);
        var token = s.customer().token();
        var other = direct(token,createPet(token)).path("rankingMode").asText();
        assertThat(other).isEqualTo("COLD_START");
        doReturn(false).when(properties).adaptiveEnabled();
        var disabled = direct(token,s.petId()).path("modelVersion").asText();
        assertThat(disabled).isEqualTo("knowledge-based-v1");
        doReturn(true).when(properties).adaptiveEnabled();
        var restored = direct(token,s.petId());
        assertThat(restored.path("modelVersion").asText()).isEqualTo("adaptive-v2");
        var revision = jdbc.queryForObject("select profile_revision from recommendation_requests where id=?",
                Long.class,UUID.fromString(restored.path("recommendationId").asText()));
        assertThat(revision).isEqualTo(3L);
        assertThat(count(s.petId())).isEqualTo(3);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(Path.of("target/" + name + ".json").toFile(),
                Map.of("feedback",feedback,"options",rows,"retry",retry,"foreign",denied,
                        "otherPet",other,"disabled",disabled,"restoredRevision",revision));
    }

    @Test void legacyMobileBooking() throws Exception {
        Assumptions.assumeTrue(System.getenv("PETCARE_LEGACY_EXPORT") != null);
        var s = fixture();
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),catalogId(26));
        runClient(s,"legacy44",List.of("node","web/tests/cross-platform.browser.mjs","--legacy"),120);
        assertThat(count(s.petId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from bookings where pet_id=? and total_amount=240000",
                Integer.class,s.petId())).isOne();
    }

    @Test void expoGo() throws Exception {
        Assumptions.assumeTrue("emulator-5572".equals(System.getenv("PETCARE_EMULATOR")));
        var s = fixture();
        jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),catalogId(26));
        runClient(s,"native43",List.of(ROOT.resolve(".venv/Scripts/python.exe").toString(),
                "-u","mobile/tests/expo_go.py"),600);
        assertThat(count(s.petId())).isOne();
        assertThat(jdbc.queryForObject("select count(*) from bookings where pet_id=? and total_amount=240000",
                Integer.class,s.petId())).isOne();
    }

    private JsonNode post(String token, String path, Object body) {
        var result = send(POST,path,token,body);
        assertThat(result.getStatusCode().value()).as(path).isEqualTo(200);
        return json(result).path("data");
    }

    private JsonNode select(String token) {
        var offer = post(token,CHAT,Map.of("action","MESSAGE","requestId",UUID.randomUUID(),"message",QUESTION));
        var card = offer.at("/choices/0");
        var body = Map.of("action","PLAN","requestId",UUID.randomUUID(),"conversationId",offer.get("conversationId"),
                "revision",offer.get("revision"),"choiceId",card.get("id"),"recommendationId",card.get("recommendationId"),"optionId",card.get("optionId"));
        var response = post(token,CHAT,body);
        assertThat(post(token,CHAT,body).path("feedbackPrompt")).isEqualTo(response.path("feedbackPrompt"));
        assertThat(response.at("/feedbackPrompt/feedbackEligible").asBoolean()).isTrue();
        return response;
    }

    private int feedback(String token, JsonNode reply) {
        var prompt = reply.get("feedbackPrompt");
        return send(POST,RECS+"/"+prompt.path("recommendationId").asText()+"/feedback",token,
                Map.of("optionId", prompt.get("optionId"),"reasons",List.of("SHORT_DURATION"))).getStatusCode().value();
    }

    private JsonNode direct(String token, UUID pet) {
        return post(token,RECS,Map.of("petId",pet,"serviceIds",List.of(catalogId(1),catalogId(9),catalogId(10)),
                "budget",400000,"maxDurationMinutes",120,"requestId",UUID.randomUUID()));
    }

    @Test void ownershipPetIsolationAndFlagRoundTrip() {
        var a = newUser("CUSTOMER");
        var b = newUser("CUSTOMER");
        var mimi = createPet(a.token());
        var other = createPet(b.token());
        var selected = select(a.token());
        var path = CHAT+"/"+selected.path("conversationId").asText();
        assertThat(send(GET,path,b.token(),null).getStatusCode().value()).isIn(403,404);
        assertThat(feedback(b.token(),selected)).isEqualTo(404);
        assertThat(post(b.token(),CHAT,Map.of("action","START","requestId",UUID.randomUUID())).has("pendingFeedback")).isFalse();
        assertThat(feedback(a.token(),selected)).isEqualTo(201);
        assertThat(count(other)).isZero();
        assertThat(count(mimi)).isOne();
        var second = createPet(a.token());
        assertThat(direct(a.token(),second).path("rankingMode").asText()).isEqualTo("COLD_START");
        assertThat(count(second)).isZero();
        var adaptive = direct(a.token(),mimi);
        assertThat(adaptive.path("rankingMode").asText()).isEqualTo("ADAPTIVE");
        doReturn(false).when(properties).adaptiveEnabled();
        var disabled = direct(a.token(),mimi);
        assertThat(disabled.path("modelVersion").asText()).isEqualTo("knowledge-based-v1");
        assertThat(disabled.path("rankingMode").asText()).isEqualTo("FEATURE_DISABLED");
        assertThat(count(mimi)).isOne();
        doReturn(true).when(properties).adaptiveEnabled();
        var enabled = direct(a.token(),mimi);
        assertThat(enabled.path("modelVersion").asText()).isEqualTo("adaptive-v2");
        assertThat(enabled.at("/recommendations/0/score")).isEqualTo(adaptive.at("/recommendations/0/score"));
        assertThat(jdbc.queryForObject("select profile_revision from recommendation_requests where id=?",
                Long.class,UUID.fromString(enabled.path("recommendationId").asText()))).isEqualTo(1L);
    }

    private List<Integer> race(String web, String mobile, JsonNode a, JsonNode b) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> { barrier.await(); return feedback(web,a); });
            var right = pool.submit(() -> { barrier.await(); return feedback(mobile,b); });
            return List.of(left.get(20,TimeUnit.SECONDS),right.get(20,TimeUnit.SECONDS));
        }
    }

    @Test void twoLoginsLearnExactlyOncePerRecommendation() throws Exception {
        var a = newUser("CUSTOMER");
        var pet = createPet(a.token());
        var mobile = login(a.email());
        var first = select(a.token());
        assertThat(race(a.token(),mobile,first,first)).containsExactlyInAnyOrder(200,201);
        assertThat(feedback(mobile,first)).isEqualTo(200);
        assertThat(count(pet)).isOne();
        assertThat(race(a.token(),mobile,select(a.token()),select(mobile))).containsExactly(201,201);
        assertThat(count(pet)).isEqualTo(3);
        assertThat(jdbc.queryForList("select profile_revision from recommendation_feedback order by profile_revision",Long.class))
                .containsExactly(1L,2L,3L);
    }

    // Bounded waves on the disposable database. Timing excludes setup and assertions.
    private record Sample(String operation, int concurrency, int status, long nanos) {}
    private void waves(List<Sample> samples, int width, String op, int expected,
                       java.util.function.IntUnaryOperator call) throws Exception {
        try (var pool = Executors.newFixedThreadPool(width)) {
            for (int offset = 0; offset < 30; offset += width) {
                var barrier = new CyclicBarrier(width);
                var batch = new ArrayList<Future<Sample>>();
                for (int i = offset; i < offset + width; i++) {
                    int index = i;
                    batch.add(pool.submit(() -> {
                        barrier.await(10,TimeUnit.SECONDS);
                        long start = System.nanoTime();
                        int status = call.applyAsInt(index);
                        return new Sample(op,width,status,System.nanoTime()-start);
                    }));
                }
                for (var task : batch) {
                    var sample = task.get(20,TimeUnit.SECONDS);
                    samples.add(sample);
                    assertThat(sample.status()).as(op).isEqualTo(expected);
                }
            }
        }
    }

    @Test void boundedHttpWaves() throws Exception {
        var samples = new ArrayList<Sample>();
        var token = newUser("CUSTOMER").token();
        var pet = createPet(token);
        var outsider = newUser("CUSTOMER").token();
        int total = 0;
        var deadlocks = "select deadlocks from pg_stat_database where datname=current_database()";
        long before = jdbc.queryForObject(deadlocks,Long.class);
        for (int width : List.of(1,5,10)) {
            var selected = new ArrayList<JsonNode>();
            for (int i=0; i<30; i++) {
                var offer = direct(token,pet);
                post(token,RECS+"/"+offer.path("recommendationId").asText()+"/events",
                        Map.of("eventType","SELECTED","optionId",offer.at("/recommendations/0/optionId")));
                selected.add(offer);
            }
            assertThat(count(pet)).isEqualTo(total);
            waves(samples,width,"catalog",200,i -> send(GET,"/api/v1/services?size=50",null,null)
                    .getStatusCode().value());
            waves(samples,width,"workflow",200,i -> {
                var result = direct(token,pet);
                assertThat(result.path("recommendations").size()).isEqualTo(3);
                return 200;
            });
            for (String op : List.of("foreign","feedback","retry")) {
                int expected = op.equals("foreign") ? 404 : op.equals("feedback") ? 201 : 200;
                waves(samples,width,op,expected,i -> {
                    var item = selected.get(i);
                    return send(POST,RECS+"/"+item.path("recommendationId").asText()+"/feedback",
                            op.equals("foreign") ? outsider : token,
                            Map.of("optionId",item.at("/recommendations/0/optionId"),"reasons",List.of("LOW_PRICE")))
                            .getStatusCode().value();
                });
            }
            total += selected.size();
            assertThat(count(pet)).isEqualTo(total);
            assertThat(jdbc.queryForObject("select count(*) from recommendation_feedback where pet_id=?",
                    Integer.class,pet)).isEqualTo(total);
            double timeWeight = jdbc.queryForObject("select w_duration from recommendation_preferences where pet_id=?",
                    Double.class,pet);
            assertThat(Math.abs(timeWeight - 0.25*Math.pow(0.9,total))).isLessThan(1e-10);
        }
        long delta = jdbc.queryForObject(deadlocks,Long.class) - before;
        assertThat(delta).isZero();
        MAPPER.writeValue(Path.of("target/waves.json").toFile(),Map.of("samples",samples,
                "deadlocks",delta,"revision",count(pet),"rows",total));
    }

    @Test void allFifteenUseTheirOwnPriceDurationAndSkill() {
        var s = fixture();
        var token = s.customer().token();
        var other = newUser("CUSTOMER");
        var path = "/api/v1/bookings/quote";
        var fresh = Map.of("petId",s.petId(),"serviceIds",List.of(catalogId(26)));
        assertThat(send(POST,path,other.token(),fresh).getStatusCode().value()).isEqualTo(404);
        assertThat(send(POST,path,token,Map.of("petId",s.petId(),"serviceIds",List.of(catalogId(26),catalogId(18))))
                .getStatusCode().value()).isEqualTo(422);
        assertThat(send(POST,path,token,Map.of("petId",s.petId(),"serviceIds",List.of(catalogId(26)),"promotionCode","NO_CODE"))
                .getStatusCode().value()).isEqualTo(422);
        var before = jdbc.queryForObject("select count(*) from loyalty_accounts",Integer.class);
        assertThat(post(token,path,fresh).path("total").asInt()).isEqualTo(240000);
        assertThat(jdbc.queryForObject("select count(*) from loyalty_accounts",Integer.class)).isEqualTo(before);
        for (int n=17;n<=31;n++) {
            var date = s.date().plusDays(n-16);
            var shift = jdbc.queryForObject("""
                    insert into schedules(staff_id,work_date,start_time,end_time) values(?,?,'08:00','10:00') returning id
                    """,UUID.class,s.staffId(),date);
            jdbc.update("""
                    insert into time_slots(schedule_id,start_time,end_time)
                    select ?,t,t+interval '15 minutes' from generate_series((?::date+time '08:00') at time zone 'Asia/Ho_Chi_Minh',
                    (?::date+time '09:45') at time zone 'Asia/Ho_Chi_Minh',interval '15 minutes') t
                    """,shift,date,date);
            var id = catalogId(n);
            var slots = "/api/v1/schedules/slots/available?date="+date+"&serviceId="+id+"&petId="+s.petId();
            assertThat(json(send(GET,slots,token,null)).at("/data/staff").size()).isZero();
            jdbc.update("insert into staff_skills(staff_id,service_id) values(?,?)",s.staffId(),id);
            var slot = json(send(GET,slots,token,null)).at("/data/staff/0/slots/0/slotId");
            assertThat(slot.isTextual()).as("service %d",n).isTrue();
            var quote = post(token,path,Map.of("petId",s.petId(),"serviceIds",List.of(id)));
            var booked = send(POST,"/api/v1/bookings",token,Map.of("petId",s.petId(),"schedulingMode","SEQUENTIAL",
                    "items",List.of(Map.of("serviceId",id,"timeSlotId",slot))));
            assertThat(booked.getStatusCode().is2xxSuccessful()).as("booking %d",n).isTrue();
            var data = json(booked).path("data");
            assertThat(data.path("items").size()).isOne();
            assertThat(data.path("totalAmount").asInt()).isEqualTo(quote.path("total").asInt());
            var item = data.at("/items/0");
            assertThat(Duration.between(OffsetDateTime.parse(item.get("startTime").asText()),
                    OffsetDateTime.parse(item.get("endTime").asText())).toMinutes()).isEqualTo(quote.path("durationMinutes").asLong());
        }
        jdbc.update("update pets set is_active=false where id=?",s.petId());
        assertThat(send(POST,path,token,fresh).getStatusCode().value()).isEqualTo(404);
    }
}
