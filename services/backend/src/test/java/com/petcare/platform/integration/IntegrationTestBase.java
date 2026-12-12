package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.petcare.platform.auth.service.AuthEmailSender;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.TestPropertySource(properties = "app.ai.agent-enabled=false")
public abstract class IntegrationTestBase {

    // Hai container dùng chung cho mọi lớp test, khởi động một lần
    static final PostgreSQLContainer<?> POSTGRES;
    static final RabbitMQContainer RABBIT;

    static {
        // Tránh lỗi múi giờ "Asia/Saigon" của PostgreSQL 16 trên Windows
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));

        POSTGRES = new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
                .withInitScript("init-test.sql");
        RABBIT = new RabbitMQContainer("rabbitmq:3.13-alpine")
                .withEnv("RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS", "+S 2:2")
                .withStartupTimeout(java.time.Duration.ofMinutes(3));
        POSTGRES.start();
        RABBIT.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        registry.add("spring.cache.type", () -> "none");
        registry.add("app.outbox.poll-interval-ms", () -> "500");
    }

    protected static final ObjectMapper MAPPER = new ObjectMapper();
    protected static final String PASSWORD = "Passw0rd!123";
    private static final AtomicLong COUNTER = new AtomicLong(System.nanoTime() % 90_000_000L);

    @Autowired
    protected TestRestTemplate rest;

    @Autowired
    protected JdbcTemplate jdbc;

    @MockBean
    protected AuthEmailSender emailSender;

    protected String emailedCode(String email, String purpose) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(emailSender, org.mockito.Mockito.atLeastOnce()).send(
                org.mockito.ArgumentMatchers.eq(email), org.mockito.ArgumentMatchers.eq(purpose),
                code.capture(), org.mockito.ArgumentMatchers.anyInt());
        return code.getValue();
    }

    protected record TestUser(UUID id, String email, String fullName, String token) {}

    protected record Scenario(TestUser admin, TestUser customer, TestUser staffUser,
                              UUID petId, UUID serviceId, UUID staffId,
                              LocalDate date, List<UUID> slotIds) {}

    @BeforeEach
    void useJdkHttpClient() {
        // Client mặc định của TestRestTemplate lỗi khi gặp 401 trên POST, dùng client của JDK
        rest.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @BeforeEach
    void cleanDatabase() {
        // Reset test-modifiable tables using DELETE (safer than TRUNCATE for tables that may not exist)
        // Order matters due to FK constraints - children first
        String[] tables = {
            "booking_chat_sessions",
            "booking_status_history",
            "booking_item_slots",
            "booking_items",
            "bookings",
            "invoices",
            "payments",
            "time_slots",
            "schedules",
            "staff_skills",
            "staff",
            "pets",
            "medical_records",
            "vaccinations",
            "outbox_events",
            "notifications",
            "promotion_usages",
            "loyalty_transactions",
            "users",
            "user_roles"
        };
        for (String table : tables) {
            try {
                jdbc.update("DELETE FROM " + table);
            } catch (Exception ignored) {
                // Table may not exist in test schema - ignore
            }
        }
        // Flyway init-test.sql already seeds roles and services - just reset service durations modified by tests
        try {
            jdbc.update("UPDATE services SET duration_minutes = 30 WHERE name = 'Kham tong quat' AND duration_minutes != 30");
        } catch (Exception ignored) {}
    }

    // ─── HTTP ──────────────────────────────────────────────────────────────

    protected ResponseEntity<String> send(HttpMethod method, String path, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    protected JsonNode json(ResponseEntity<String> response) {
        try {
            return MAPPER.readTree(response.getBody());
        } catch (Exception e) {
            throw new IllegalStateException("Invalid JSON: " + response.getBody(), e);
        }
    }

    protected UUID idOf(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().is2xxSuccessful())
                .as(String.valueOf(response.getBody())).isTrue();
        return UUID.fromString(json(response).path("data").path("id").asText());
    }

    // ─── Người dùng ────────────────────────────────────────────────────────

    protected TestUser newUser(String role) {
        long n = COUNTER.incrementAndGet();
        String email = "user" + n + "@test.petcare.vn";
        String fullName = "Test User " + n;
        String phone = "09" + String.format("%08d", n % 100_000_000L);

        ResponseEntity<String> register = send(HttpMethod.POST, "/api/v1/auth/register", null,
                Map.of("fullName", fullName, "email", email, "password", PASSWORD, "phone", phone));
        assertThat(register.getStatusCode().is2xxSuccessful())
                .as("register: " + register.getBody()).isTrue();
        ResponseEntity<String> verified = send(HttpMethod.POST, "/api/v1/auth/register/verify", null,
                Map.of("email", email, "challengeId", json(register).path("data").path("challengeId").asText(),
                        "code", emailedCode(email, "REGISTER")));
        assertThat(verified.getStatusCode()).as(verified.getBody()).isEqualTo(HttpStatus.CREATED);

        if (!"CUSTOMER".equals(role)) {
            promote(email, role);
        }
        UUID id = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
        return new TestUser(id, email, fullName, login(email));
    }

    // Đổi vai trò bằng SQL (giống cách làm khi chạy thử thủ công), rồi đăng nhập lại để lấy token
    private void promote(String email, String role) {
        jdbc.update("delete from user_roles where user_id = (select id from users where email = ?)", email);
        jdbc.update("update users set role = ? where email = ?", role, email);
        jdbc.update("insert into user_roles (user_id, role_id) "
                + "select u.id, r.id from users u, roles r where u.email = ? and r.name = ?", email, role);
    }

    protected String login(String email) {
        ResponseEntity<String> response = send(HttpMethod.POST, "/api/v1/auth/login", null,
                Map.of("email", email, "password", PASSWORD));
        assertThat(response.getStatusCode()).as("login: " + response.getBody()).isEqualTo(HttpStatus.OK);
        return json(response).path("data").path("accessToken").asText();
    }

    protected UUID createPet(String token) {
        return idOf(send(HttpMethod.POST, "/api/v1/pets", token,
                Map.of("name", "Mimi", "species", "Cat", "gender", "FEMALE")));
    }

    // ─── Kịch bản đặt lịch: dịch vụ 30 phút, nhân viên, ca sáng ngày mai (4 khung) ─────

    protected Scenario newScenario(String staffRole) {
        TestUser admin = newUser("ADMIN");
        TestUser customer = newUser("CUSTOMER");
        TestUser staffUser = newUser(staffRole);

        UUID petId = createPet(customer.token());
        UUID serviceId = idOf(send(HttpMethod.POST, "/api/v1/services", admin.token(),
                Map.of("name", "Kham tong quat", "description", "Test",
                        "basePrice", 150000, "durationMinutes", 30)));
        UUID staffId = idOf(send(HttpMethod.POST, "/api/v1/staff", admin.token(),
                Map.of("userId", staffUser.id().toString())));

        if (!"VETERINARIAN".equals(staffRole)) {
            ResponseEntity<String> skills = send(HttpMethod.POST, "/api/v1/staff/" + staffId + "/skills",
                    admin.token(), Map.of("serviceIds", List.of(serviceId.toString()),
                            "proficiencyLevel", "EXPERT"));
            assertThat(skills.getStatusCode().is2xxSuccessful()).as(skills.getBody()).isTrue();
        }

        LocalDate date = LocalDate.now().plusDays(1);
        // Existing installations may still contain 30-minute reservations. Keep this fixture for legacy workflows.
        UUID scheduleId = UUID.randomUUID();
        jdbc.update("insert into schedules(id, staff_id, work_date, start_time, end_time) values (?,?,?,'08:00','10:00')",
                scheduleId, staffId, date);
        jdbc.update("""
                insert into time_slots(schedule_id, start_time, end_time)
                select ?, start_at, start_at + interval '30 minutes'
                from generate_series((?::date + time '08:00') at time zone 'Asia/Ho_Chi_Minh',
                    (?::date + time '09:30') at time zone 'Asia/Ho_Chi_Minh', interval '30 minutes') start_at
                """, scheduleId, date, date);

        Scenario partial = new Scenario(admin, customer, staffUser, petId, serviceId, staffId, date, List.of());
        List<UUID> slotIds = availableSlotIds(partial);
        assertThat(slotIds).as("4 khung gio 30 phut tu 08:00 den 10:00").hasSize(4);
        return new Scenario(admin, customer, staffUser, petId, serviceId, staffId, date, slotIds);
    }

    protected List<UUID> availableSlotIds(Scenario s) {
        ResponseEntity<String> response = send(HttpMethod.GET,
                "/api/v1/schedules/slots/available?date=" + s.date() + "&serviceId=" + s.serviceId() + "&staffId=" + s.staffId(),
                s.customer().token(), null);
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        List<UUID> ids = new ArrayList<>();
        for (JsonNode staff : json(response).path("data").path("staff")) {
            for (JsonNode slot : staff.path("slots")) {
                ids.add(UUID.fromString(slot.path("slotId").asText()));
            }
        }
        return ids;
    }

    protected Map<String, Object> bookingBody(UUID petId, UUID serviceId, UUID slotId) {
        return Map.of("petId", petId.toString(),
                "items", List.of(Map.of("serviceId", serviceId.toString(),
                        "timeSlotId", slotId.toString())));
    }

    protected void assignReserved(UUID bookingId, TestUser operator) {
        JsonNode items = json(send(HttpMethod.GET, "/api/v1/bookings/" + bookingId, operator.token(), null))
                .at("/data/items");
        for (JsonNode item : items) {
            String slot = item.path("timeSlotId").asText();
            var result = send(HttpMethod.POST, "/api/v1/bookings/queue/" + bookingId + "/"
                    + item.path("id").asText() + "/assign", operator.token(),
                    Map.of("expectedSlotId", slot, "targetSlotId", slot));
            assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
        }
    }

    // ─── Chờ điều kiện (dùng cho việc gửi sự kiện bất đồng bộ) ────────────────

        // Đưa một lịch hẹn qua đủ các bước đến COMPLETED, trả về mã lịch hẹn
    protected UUID completedBooking(Scenario s) {
        UUID slot = s.slotIds().get(0);
        UUID bookingId = idOf(send(HttpMethod.POST, "/api/v1/bookings", s.customer().token(),
                bookingBody(s.petId(), s.serviceId(), slot)));

        assignReserved(bookingId, s.admin());

        // Kéo giờ khung về hiện tại để được phép bắt đầu
        jdbc.update("update time_slots set start_time = now() - interval '10 minutes', "
                + "end_time = now() + interval '20 minutes' where id = ?", slot);

        ResponseEntity<String> start = send(HttpMethod.POST, "/api/v1/bookings/" + bookingId + "/start",
                s.admin().token(), null);
        assertThat(start.getStatusCode()).as(start.getBody()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> complete = send(HttpMethod.POST, "/api/v1/bookings/" + bookingId + "/complete",
                s.admin().token(), null);
        assertThat(complete.getStatusCode()).as(complete.getBody()).isEqualTo(HttpStatus.OK);
        return bookingId;
    }
    
    protected void eventually(String description, BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("Timed out waiting for: " + description);
    }
}
