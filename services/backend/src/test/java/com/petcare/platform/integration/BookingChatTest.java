package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class BookingChatTest extends IntegrationTestBase {
    private ResponseEntity<String> request(Scenario s,JsonNode previous,String action,String text,UUID choice,UUID draft,String requestId,String token) {
        Map<String,Object> body=new HashMap<>();
        if(previous!=null) { body.put("conversationId",previous.path("conversationId").asText()); body.put("revision",previous.path("revision").asLong()); }
        body.put("requestId",requestId); body.put("action",action);
        if(text!=null) body.put("message",text);
        if(choice!=null) body.put("choiceId",choice);
        if(draft!=null) body.put("draftId",draft);
        return send(HttpMethod.POST,"/api/v1/ai/booking-chat",token,body);
    }
    private JsonNode turn(Scenario s,JsonNode previous,String action,String text,UUID choice,UUID draft) {
        var response=request(s,previous,action,text,choice,draft,UUID.randomUUID().toString(),s.customer().token());
        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        return json(response).path("data");
    }
    private JsonNode draft(Scenario s) {
        var start=turn(s,null,"MESSAGE","Mimi ngày "+s.date()+" buổi sáng",null,null);
        var slots=turn(s,start,"SERVICE",null,s.serviceId(),null);
        assertThat(slots.path("slots")).isNotEmpty();
        return turn(s,slots,"SLOT",null,UUID.fromString(slots.path("slots").get(0).path("id").asText()),null);
    }
    private UUID draftId(JsonNode state) { return UUID.fromString(state.path("draft").path("id").asText()); }
    private int count(Scenario s) { return jdbc.queryForObject("select count(*) from bookings where customer_id=?",Integer.class,s.customer().id()); }

    @Test void collectsFourFieldsBeforeAvailabilityAndCreatesOnlyAfterExplicitConfirmation() {
        var s=newScenario("STAFF");
        var first=turn(s,null,"START",null,null,null);
        assertThat(first.path("tools").toString()).contains("get_user_pets","get_services").doesNotContain("find_available_slots");
        assertThat(first.path("answer").asText()).contains("Mimi");
        var service=turn(s,first,"SERVICE",null,s.serviceId(),null);
        assertThat(service.path("stage").asText()).isEqualTo("DATE");
        assertThat(service.path("tools").toString()).doesNotContain("find_available_slots");
        var date=turn(s,service,"MESSAGE",s.date().toString(),null,null);
        assertThat(date.path("stage").asText()).isEqualTo("TIME");
        assertThat(date.path("tools").toString()).doesNotContain("find_available_slots");
        var slots=turn(s,date,"MESSAGE","buổi sáng",null,null);
        assertThat(slots.path("tools").toString()).contains("find_available_slots");
        assertThat(slots.path("slots").size()).isBetween(1,3);
        var draft=turn(s,slots,"SLOT",null,UUID.fromString(slots.path("slots").get(0).path("id").asText()),null);
        assertThat(draft.path("draft").path("total").decimalValue()).isEqualByComparingTo("150000");
        assertThat(count(s)).isZero();
        var confirmed=turn(s,draft,"MESSAGE","chốt lịch",null,null);
        assertThat(confirmed.path("booking").path("id").asText()).isNotBlank();
        assertThat(count(s)).isEqualTo(1);
        assertThat(confirmed.path("tools").toString()).contains("confirm_booking");
        assertThat(send(HttpMethod.POST,"/api/v1/bookings/"+confirmed.path("booking").path("id").asText()+"/mark-paid",s.admin().token(),null).getStatusCode()).isEqualTo(HttpStatus.OK);
        var resumed=json(send(HttpMethod.GET,"/api/v1/ai/booking-chat/"+confirmed.path("conversationId").asText(),s.customer().token(),null)).path("data");
        assertThat(resumed.path("booking").path("paymentStatus").asText()).isEqualTo("PAID");
    }
    @Test void onlyOwnedPetsAndSessionsCanBeUsed() {
        var s=newScenario("STAFF"); var other=newUser("CUSTOMER"); var foreignPet=createPet(other.token());
        var start=turn(s,null,"START",null,null,null);
        assertThat(request(s,start,"PET",null,foreignPet,null,"foreign-pet",s.customer().token()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(request(s,start,"MESSAGE","ngày mai",null,null,"foreign-session",other.token()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(send(HttpMethod.GET,"/api/v1/ai/booking-chat/"+start.path("conversationId").asText(),other.token(),null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(request(s,null,"START",null,null,null,"anonymous",null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
    @Test void duplicateConcurrentConfirmationCreatesOneBooking() throws Exception {
        var s=newScenario("STAFF"); var state=draft(s); var id=draftId(state);
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var latch=new java.util.concurrent.CountDownLatch(1);
            var tasks=new ArrayList<java.util.concurrent.Future<ResponseEntity<String>>>();
            for(int i=0;i<2;i++) tasks.add(pool.submit(()->{latch.await();return request(s,state,"CONFIRM",null,null,id,"same-confirm",s.customer().token());}));
            latch.countDown();
            var a=tasks.get(0).get(); var b=tasks.get(1).get();
            assertThat(a.getStatusCode()).as(a.getBody()).isEqualTo(HttpStatus.OK);
            assertThat(b.getStatusCode()).as(b.getBody()).isEqualTo(HttpStatus.OK);
            assertThat(json(a).path("data").path("booking").path("id").asText()).isEqualTo(json(b).path("data").path("booking").path("id").asText());
        }
        assertThat(count(s)).isEqualTo(1);
    }
    @Test void changedRequestInvalidatesOldDraftAndBareAgreementBeforeDraftDoesNotBook() {
        var s=newScenario("STAFF"); var initial=turn(s,null,"MESSAGE","đồng ý",null,null);
        assertThat(count(s)).isZero();
        var state=draft(s);
        var changed=turn(s,state,"MESSAGE","đồng ý nhưng đổi sang ngày "+s.date().plusDays(1),null,null);
        assertThat(count(s)).isZero();
        assertThat(request(s,state,"CONFIRM",null,null,draftId(state),"stale",s.customer().token()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(changed.path("booking").isNull()).isTrue();
        var another=draft(s);
        var rejected=turn(s,another,"MESSAGE","Không chọn 08h",null,null);
        assertThat(rejected.path("draft").isNull()).isTrue();
        assertThat(rejected.path("tools").toString()).doesNotContain("find_available_slots");
        var latestDraft=draft(s);
        var unknown=turn(s,latestDraft,"MESSAGE","Tôi có một yêu cầu khác chưa rõ",null,null);
        assertThat(unknown.path("stage").asText()).isEqualTo("CLARIFY");
        assertThat(unknown.path("draft").isNull()).isTrue();
        assertThat(unknown.path("tools").toString()).doesNotContain("find_available_slots");
    }
    @Test void slotTakenAfterDraftOffersRealAlternativesWithoutCreatingSecondBooking() {
        var s=newScenario("STAFF"); var state=draft(s);
        UUID slot=UUID.fromString(state.path("draft").path("slot").path("id").asText());
        assertThat(send(HttpMethod.POST,"/api/v1/bookings",s.customer().token(),bookingBody(s.petId(),s.serviceId(),slot)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var result=turn(s,state,"CONFIRM",null,null,draftId(state));
        assertThat(result.path("booking").isNull()).isTrue();
        assertThat(result.path("slots").toString()).doesNotContain(slot.toString());
        assertThat(count(s)).isEqualTo(1);
    }
    @Test void priceChangesRequireAnotherConfirmationAndCareNotesReachStaff() {
        var s=newScenario("STAFF"); jdbc.update("update pets set notes=? where id=?","Dị ứng dầu tắm có hương liệu; dễ sợ tiếng ồn",s.petId());
        var state=draft(s);
        assertThat(state.path("answer").asText()).contains("lưu ý");
        jdbc.update("update services set base_price=160000 where id=?",s.serviceId());
        var refreshed=turn(s,state,"CONFIRM",null,null,draftId(state));
        assertThat(refreshed.path("draft").path("total").decimalValue()).isEqualByComparingTo("160000");
        assertThat(count(s)).isZero();
        assertThat(request(s,refreshed,"CONFIRM",null,null,draftId(state),"old-draft",s.customer().token()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        var result=turn(s,refreshed,"CONFIRM",null,null,draftId(refreshed));
        assertThat(result.path("booking").path("notes").asText()).contains("Dị ứng");
        assertThat(result.path("booking").path("items").get(0).path("notes").asText()).contains("Dị ứng");
    }
    @Test void unknownNamedPetAndInvalidDatesNeverSilentlyUseDefaults() {
        var s=newScenario("STAFF");
        var state=turn(s,null,"MESSAGE","Đặt tắm cho bé KhôngCóTrongHồSơ ngày mai lúc 08:00",null,null);
        assertThat(state.path("stage").asText()).isEqualTo("PET");
        assertThat(state.path("tools").toString()).doesNotContain("find_available_slots");
        var invalid=turn(s,state,"MESSAGE","31/02/2026",null,null);
        assertThat(invalid.path("tools").toString()).doesNotContain("find_available_slots");
        assertThat(count(s)).isZero();
    }
    @Test void longServiceOnlyOffersFullConsecutiveWindows() {
        var s=newScenario("STAFF"); jdbc.update("update services set duration_minutes=150 where id=?",s.serviceId());
        var start=turn(s,null,"MESSAGE","Mimi ngày "+s.date()+" buổi sáng",null,null);
        var result=turn(s,start,"SERVICE",null,s.serviceId(),null);
        assertThat(result.path("slots")).isEmpty();
        assertThat(count(s)).isZero();
    }
    @Test void expiredDraftIsRefreshedAndRejectingADraftDoesNotCreateABooking() {
        var s=newScenario("STAFF"); var state=draft(s);
        jdbc.update("update booking_chat_sessions set state=jsonb_set(state::jsonb,'{draft,expiresAt}',to_jsonb(?::text))::text where id=?",
                java.time.Instant.now().minusSeconds(60).toString(), UUID.fromString(state.path("conversationId").asText()));
        var refreshed=turn(s,state,"CONFIRM",null,null,draftId(state));
        assertThat(refreshed.path("draft").isNull()).isTrue(); // broad morning preference returns slots for a fresh choice
        assertThat(count(s)).isZero();
        var selected=turn(s,refreshed,"SLOT",null,UUID.fromString(refreshed.path("slots").get(0).path("id").asText()),null);
        var cancelled=turn(s,selected,"MESSAGE","không đặt nữa",null,null);
        assertThat(cancelled.path("draft").isNull()).isTrue();
        assertThat(count(s)).isZero();
    }
}
