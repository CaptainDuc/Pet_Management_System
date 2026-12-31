package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class BookingChatTest extends IntegrationTestBase {
    @Override
    protected Scenario newScenario(String staffRole) {
        Scenario scenario = super.newScenario(staffRole);
        jdbc.update("update services set name=? where id=?", "Dưỡng lông", scenario.serviceId());
        return scenario;
    }

    private UUID firstProfileChoice(JsonNode reply) {
        return UUID.fromString(reply.path("choices").get(0).path("id").asText());
    }

    private void updatePet(Scenario s, double kg, String allergies) {
        var saved = send(HttpMethod.PUT, "/api/v1/pets/" + s.petId(), s.customer().token(),
                Map.of("name","Bông","species","CAT","weight",kg,"allergies",allergies,"notes","Giữ nguyên",
                        "gender","FEMALE","dateOfBirth","2022-03-04","photoUrl","https://example.org/cat.jpg"));
        assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    }

    private JsonNode currentPet(Scenario s) {
        return json(send(HttpMethod.GET, "/api/v1/pets/" + s.petId(), s.customer().token(), null)).path("data");
    }

    @Test void profileReadsLiveDataAndRequiresExplicitConfirmationForChanges() {
        var s = newScenario("STAFF");
        updatePet(s,8,"thịt gà, cá");
        var old = turn(s,null,"MESSAGE","Bông hiện tại nặng bao nhiêu kg?",null,null);
        assertThat(old.path("answer").asText()).contains("8 kg","thịt gà, cá");
        var review = turn(s,old,"MESSAGE","Bông bây giờ còn 5 kg và hết dị ứng thịt gà rồi, cập nhật giúp tôi.",null,null);
        assertThat(review.path("answer").asText()).contains("8 kg → 5 kg","thịt gà, cá → cá");
        var confirmText = turn(s,review,"MESSAGE","Xác nhận",null,null);
        assertThat(currentPet(s).path("weight").doubleValue()).isEqualTo(8);
        var id = firstProfileChoice(confirmText);
        for (int i=0; i<2; i++) {
            var res = request(s,confirmText,"PROFILE_SAVE","Xác nhận cập nhật",id,null,"update-once",s.customer().token());
            assertThat(res.getStatusCode()).as(res.getBody()).isEqualTo(HttpStatus.OK);
            assertThat(json(res).path("data").path("answer").asText()).contains("5 kg","Dị ứng · cá").doesNotContain("gà");
        }
        var updated = currentPet(s);
        assertThat(updated.path("weight").doubleValue()).isEqualTo(5);
        assertThat(updated.path("allergies").asText()).isEqualTo("cá");
        assertThat(updated.path("gender").asText()).isEqualTo("FEMALE");
        assertThat(updated.path("notes").asText()).isEqualTo("Giữ nguyên");
        assertThat(updated.path("dateOfBirth").asText()).isEqualTo("2022-03-04");
        assertThat(updated.path("photoUrl").asText()).isEqualTo("https://example.org/cat.jpg");
        assertThat(count(s)).isZero();
    }

    @Test void staleProfileReviewDoesNotOverwriteAnExternalEdit() {
        var s = newScenario("STAFF");
        updatePet(s,8,"gà");
        var draft = turn(s,null,"MESSAGE","Cập nhật cân nặng Bông 6 kg",null,null);
        updatePet(s,5.5,"");
        var stale = turn(s,draft,"PROFILE_SAVE",null,firstProfileChoice(draft),null);
        assertThat(stale.path("stage").asText()).isEqualTo("PROFILE_STALE");
        var latest = turn(s,stale,"MESSAGE","Bông có dị ứng gì không?",null,null);
        assertThat(latest.path("answer").asText()).contains("5,5 kg","Chưa ghi nhận").doesNotContain("gà");
        var edit = turn(s,latest,"PROFILE_CHANGE",null,firstProfileChoice(latest),null);
        var review = turn(s,edit,"MESSAGE","Thêm dị ứng tôm",null,null);
        var editing = turn(s,review,"PROFILE_EDIT",null,null,null);
        var changed = turn(s,editing,"MESSAGE","Nặng 4,5 kg",null,null);
        assertThat(changed.path("answer").asText()).contains("4,5 kg","tôm");
        assertThat(request(s,changed,"PROFILE_SAVE",null,firstProfileChoice(review),null,"old",s.customer().token())
                .getStatusCode().is4xxClientError()).isTrue();
        turn(s,changed,"PROFILE_CANCEL",null,null,null);
        assertThat(currentPet(s).path("weight").doubleValue()).isEqualTo(5.5);
        assertThat(currentPet(s).path("allergies").asText()).isEmpty();
    }

    @Test void multiplePetsRequireAnOwnedChoiceAndOnlyChangeTheChosenPet() {
        var s = newScenario("STAFF");
        updatePet(s,8,"gà, bò");
        UUID other = createPet(s.customer().token());
        UUID stranger = createPet(newUser("CUSTOMER").token());
        var which = turn(s,null,"MESSAGE","Xóa tất cả dị ứng",null,null);
        assertThat(which.path("stage").asText()).isEqualTo("PROFILE_PICK");
        assertThat(request(s,which,"PROFILE_PICK",null,stranger,null,"wrong",s.customer().token())
                .getStatusCode().is4xxClientError()).isTrue();
        var review = turn(s,which,"PROFILE_PICK","Bông",s.petId(),null);
        assertThat(review.path("answer").asText()).contains("gà, bò → Chưa ghi nhận");
        turn(s,review,"PROFILE_SAVE",null,firstProfileChoice(review),null);
        assertThat(currentPet(s).path("allergies").asText()).isEmpty();
        assertThat(jdbc.queryForObject("select name from pets where id=?",String.class,other)).isEqualTo("Mimi");
    }

    @Test void firstProfileRequiresReviewAndResumesOriginalRequest() {
        var customer = newUser("CUSTOMER");
        var s = new Scenario(null,customer,null,null,null,null,null,List.of());
        String message = "Tôi muốn tắm cho chó, ngân sách khoảng 300k";
        var start = turn(s,null,"MESSAGE",message,null,null);
        assertThat(start.path("stage").asText()).as(start.toString()).isEqualTo("PROFILE_DETAILS");
        var details = turn(s,start,"MESSAGE","Bé tên Milo, Poodle, đực, 5kg, 2 tuổi",null,null);
        assertThat(details.path("answer").asText()).contains("dị ứng");
        var review = turn(s,details,"MESSAGE","Dị ứng thịt gà",null,null);
        assertThat(review.path("answer").asText()).contains("Milo","Poodle","5 kg","thịt gà","2 tuổi");
        var edit = turn(s,review,"PROFILE_EDIT",null,null,null);
        var revised = turn(s,edit,"MESSAGE","Nặng 5,5 kg",null,null);
        assertThat(revised.path("answer").asText()).contains("5.5 kg");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pets WHERE owner_id=?",Integer.class,customer.id())).isZero();
        UUID choice = UUID.fromString(revised.path("choices").get(0).path("id").asText());
        for (int i=0;i<2;i++) {
            var result = request(s,revised,"PROFILE_SAVE",null,choice,null,"save",customer.token());
            assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
            var saved = json(result).path("data");
            assertThat(saved.path("choices").get(0).path("label").asText()).isEqualTo(message);
        }
        assertThat(jdbc.queryForObject("SELECT name FROM pets WHERE owner_id=? AND species='DOG' AND weight=5.5 AND allergies='thịt gà'",String.class,customer.id())).isEqualTo("Milo");
    }

    @Test void newCustomerCanBrowseWithoutStartingAProfile() {
        newScenario("STAFF");
        var customer = newUser("CUSTOMER");
        var s = new Scenario(null,customer,null,null,null,null,null,List.of());
        var services = turn(s,null,"MESSAGE","Bên mình có dịch vụ gì?",null,null);
        assertThat(services.path("stage").asText()).isEqualTo("SERVICES");
        var prices = turn(s,services,"MESSAGE","Bảng giá dịch vụ",null,null);
        assertThat(prices.path("stage").asText()).isEqualTo("PRICE");
    }

    @Test void firstProfileUnderstandsShortReplies() {
        var customer = newUser("CUSTOMER");
        var s = new Scenario(null,customer,null,null,null,null,null,List.of());
        var start = turn(s,null,"START",null,null,null);
        assertThat(start.path("choices").size()).isZero();
        var begin = turn(s,start,"MESSAGE","Tạo hồ sơ thú cưng",null,null);
        var details = turn(s,begin,"MESSAGE","Milo, chó, 5 kg",null,null);
        var review = turn(s,details,"MESSAGE","Thịt gà",null,null);
        assertThat(review.path("answer").asText()).contains("Milo · Chó","5 kg","Thịt gà");
    }

    @Test void firstProfileCanBeCancelledAndCannotBeSavedByText() {
        var customer = newUser("CUSTOMER");
        var s = new Scenario(null,customer,null,null,null,null,null,List.of());
        var start = turn(s,null,"MESSAGE","Tạo hồ sơ mèo tên Bông",null,null);
        var review = turn(s,start,"PROFILE_SKIP",null,null,null);
        assertThat(review.path("stage").asText()).isEqualTo("PROFILE_REVIEW");
        var again = turn(s,review,"MESSAGE","xác nhận",null,null);
        var cancelled = turn(s,again,"PROFILE_CANCEL",null,null,null);
        assertThat(cancelled.path("stage").asText()).isEqualTo("PROFILE_CANCELLED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pets WHERE owner_id=?",Integer.class,customer.id())).isZero();
    }

    @Test void askingForAnExamStopsAPendingGroomingDraft() {
        var s = newScenario("STAFF");
        var result = turn(s, draft(s), "MESSAGE", "Đổi sang đặt lịch khám cho Mimi", null, null);
        assertThat(result.path("answer").asText()).contains("bệnh viện thú y");
        assertThat(result.path("draft").isNull()).isTrue();
        assertThat(result.path("slots")).isEmpty();
        turn(s, result, "MESSAGE", "chốt lịch", null, null);
        assertThat(count(s)).isZero();
    }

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

    @Test void bothChatsReadOnlyTheSelectedPetsCompletedServiceNotes() {
        var s = newScenario("STAFF");
        var otherPet = createPet(s.customer().token());
        jdbc.update("update pets set name='Bông' where id=?", otherPet);
        UUID booking = UUID.randomUUID();
        jdbc.update("insert into bookings(id,customer_id,pet_id) values(?,?,?)", booking, s.customer().id(), s.petId());
        UUID nail = UUID.fromString("ca4e1000-0000-4000-8000-000000000004");
        UUID older = UUID.randomUUID();
        jdbc.update("insert into bookings(id,customer_id,pet_id) values(?,?,?)", older, s.customer().id(), s.petId());
        jdbc.update("""
                insert into booking_items(booking_id,service_id,status,unit_price,completed_at,care_result)
                values(?,?,'COMPLETED',0,now()-interval '2 days','Gỡ rối ở đuôi'),
                      (?,?,'COMPLETED',0,now()-interval '3 days','Cần nghỉ giữa hai chân'),
                      (?,?,'IN_PROGRESS',0,null,'Ghi chú chưa hoàn tất'),
                      (?,?,'COMPLETED',0,now()-interval '30 days','Ghi chú tháng trước')
                """, booking, s.serviceId(), booking, nail, booking, nail, older, nail);
        String q = "Lần trước bé có lưu ý gì khi cắt móng?";
        var prompt = turn(s, null, "MESSAGE", q, null, null);
        assertThat(prompt.path("choices")).hasSize(2);
        assertThat(prompt.path("answer").asText()).doesNotContain("hai chân");
        var stranger = newUser("CUSTOMER");
        UUID foreignPet = createPet(stranger.token());
        assertThat(request(s, prompt, "PET", null, foreignPet, null, "foreign-pet", s.customer().token()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        var result = turn(s, prompt, "PET", null, s.petId(), null);
        assertThat(result.path("answer").asText()).contains("Mimi", "Cắt móng", "Cần nghỉ giữa hai chân")
                .doesNotContain("Gỡ rối", "chưa hoàn tất", "tháng trước");
        assertThat(result.path("draft").isNull()).isTrue();
        assertThat(count(s)).isEqualTo(2);
        var empty = turn(s, null, "MESSAGE", "Lịch sử chăm sóc của Bông", null, null);
        assertThat(empty.path("answer").asText()).contains("Bông", "chưa có").doesNotContain("hai chân");

        String tips = "/api/v1/ai/tips";
        var chosen = json(send(HttpMethod.POST, tips, s.customer().token(), Map.of("question", q, "petId", s.petId())));
        assertThat(chosen.at("/data/answer").asText()).isEqualTo(result.path("answer").asText());
        assertThat(chosen.at("/data/petId").asText()).isEqualTo(s.petId().toString());
        assertThat(chosen.at("/data/serviceIds")).extracting(JsonNode::asText)
                .containsExactlyInAnyOrder(nail.toString(), s.serviceId().toString());
        assertThat(json(send(HttpMethod.POST, tips, s.customer().token(), Map.of("question", q)))
                .at("/data/mode").asText()).isEqualTo("care_history_pet");
        assertThat(send(HttpMethod.POST, tips, stranger.token(), Map.of("question", q, "petId", s.petId())).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        var latest = json(send(HttpMethod.POST, tips, s.customer().token(), Map.of(
                "question", "Xem ghi nhận lần chăm sóc gần nhất của Mimi", "petId", s.petId()))).path("data");
        assertThat(latest.path("mode").asText()).isEqualTo("care_history");
        assertThat(latest.path("answer").asText()).contains("Ghi nhận lần gần nhất của Mimi", "Gỡ rối ở đuôi", "Cần nghỉ giữa hai chân")
                .doesNotContain("Ghi chú chưa hoàn tất", "Ghi chú tháng trước");
        jdbc.update("update booking_items set care_result=null where service_id=? and booking_id=?", nail, booking);
        assertThat(turn(s, null, "MESSAGE", "Lần cắt móng trước của Mimi có lưu ý gì?", null, null)
                .path("answer").asText()).contains("chưa để lại ghi chú").doesNotContain("Gỡ rối", "tháng trước");
    }

    @Test void careHandoffPreservesPetAndTimeAndLeavesAnExistingDraftAlone() {
        var s = newScenario("VETERINARIAN");
        var old = draft(s);
        UUID bong = createPet(s.customer().token());
        jdbc.update("update pets set name='Bông' where id=?", bong);
        String message = "Vậy sáng mai đặt lại cho Bông nhé";
        var tips = json(send(HttpMethod.POST, "/api/v1/ai/tips", s.customer().token(),
                Map.of("question", message, "petId", s.petId()))).path("data");
        assertThat(tips.path("mode").asText()).isEqualTo("booking");
        assertThat(tips.path("petId").asText()).isEqualTo(bong.toString());
        String path = "/api/v1/ai/booking-chat";
        var body = new HashMap<String,Object>();
        body.put("action","FROM_CARE"); body.put("message",message);
        body.put("requestId",UUID.randomUUID()); body.put("choiceId",bong);
        body.put("serviceIds",List.of(s.serviceId()));
        var result = send(HttpMethod.POST,path,s.customer().token(),body);
        assertThat(result.getStatusCode()).as(result.getBody()).isEqualTo(HttpStatus.OK);
        var slots = json(result).path("data");
        assertThat(slots.path("slots")).isNotEmpty();
        assertThat(slots.at("/slots/0/startTime").asText()).startsWith(s.date().toString());
        var review = turn(s,slots,"SLOT",null,UUID.fromString(slots.at("/slots/0/id").asText()),null);
        assertThat(review.at("/draft/petId").asText()).isEqualTo(bong.toString());
        assertThat(review.at("/draft/items/0/serviceId").asText()).isEqualTo(s.serviceId().toString());
        var original = json(send(HttpMethod.GET,path+"/"+old.path("conversationId").asText(),s.customer().token(),null));
        assertThat(original.at("/data/draft/id").asText()).isEqualTo(draftId(old).toString());
        body.put("serviceIds",List.of(s.serviceId(), UUID.fromString("ca4e1000-0000-4000-8000-000000000009")));
        assertThat(send(HttpMethod.POST,path,s.customer().token(),body).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        body.put("requestId", UUID.randomUUID());
        var multiple=json(send(HttpMethod.POST,path,s.customer().token(),body)).path("data");
        assertThat(multiple.path("stage").asText()).isEqualTo("SERVICE");
        assertThat(multiple.path("choices")).filteredOn(c -> c.path("selected").asBoolean()).hasSize(2);
        jdbc.update("update services set name='Dưỡng lông mượt bàn giao' where id=?",s.serviceId());
        String priceQuestion = "Giá Dưỡng lông mượt bàn giao cho Bông sáng mai là bao nhiêu?";
        var price = json(send(HttpMethod.POST,"/api/v1/ai/tips",s.customer().token(),Map.of("question",priceQuestion))).path("data");
        assertThat(price.path("petId").asText()).isEqualTo(bong.toString());
        assertThat(price.path("serviceIds")).extracting(JsonNode::asText).contains(s.serviceId().toString());
        body.put("message","Vậy đặt lại nhé"); body.put("previousQuestion",priceQuestion);
        body.put("requestId", UUID.randomUUID());
        body.put("serviceIds",List.of(s.serviceId()));
        var fromPrice=json(send(HttpMethod.POST,path,s.customer().token(),body)).path("data");
        assertThat(fromPrice.path("slots")).isNotEmpty();
        assertThat(fromPrice.at("/slots/0/startTime").asText()).startsWith(s.date().toString());
        body.put("choiceId",createPet(newUser("CUSTOMER").token()));
        body.put("requestId", UUID.randomUUID());
        assertThat(send(HttpMethod.POST,path,s.customer().token(),body).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(count(s)).isZero();
    }

    @Test void customerQuotesByNameOrAliasAndChoosesAmongRealAlternatives() {
        var s = newScenario("STAFF");
        String tips = "/api/v1/ai/tips";
        var basic = json(send(HttpMethod.POST,tips,s.customer().token(),Map.of("question","Cắt móng bao nhiêu?"))).path("data");
        assertThat(basic.path("answer").asText()).contains("Cắt móng: 50.000 đ · 30 phút").doesNotContain("mài dũa");
        assertThat(basic.path("serviceIds")).extracting(JsonNode::asText).containsExactly("ca4e1000-0000-4000-8000-000000000004");
        var polish = json(send(HttpMethod.POST,tips,s.customer().token(),Map.of("question","mai mong bao nhieu?"))).path("data");
        assertThat(polish.path("answer").asText()).contains("Cắt & mài dũa móng: 40.000 đ · 15 phút");
        assertThat(polish.path("serviceIds")).extracting(JsonNode::asText).containsExactly("ca4e1000-0000-4000-8000-000000000010");
        var combos = json(send(HttpMethod.POST,tips,s.customer().token(),Map.of("question","Combo nào?"))).path("data");
        assertThat(combos.path("serviceOptions")).hasSizeGreaterThan(1).allMatch(c -> c.path("name").asText().startsWith("Combo"));
        assertThat(combos.has("serviceIds")).isFalse();
        var start = turn(s,null,"MESSAGE","Làm móng giá bao nhiêu?",null,null);
        assertThat(start.path("stage").asText()).isEqualTo("PRICE");
        assertThat(start.path("choices")).hasSize(2);
        var next = turn(s,start,"MESSAGE","2",null,null);
        var menu = turn(s,next,"EDIT_SERVICES",null,null,null);
        assertThat(menu.path("choices")).filteredOn(c -> c.path("selected").asBoolean())
                .extracting(c -> c.path("id").asText()).containsExactly(start.at("/choices/1/id").asText());
        assertThat(count(s)).isZero();
    }

    @Test void readingHistoryKeepsTheDraftAndShowsItAgainBeforeBooking() {
        var s = newScenario("STAFF");
        var review = draft(s);
        var history = turn(s, review, "MESSAGE", "Lịch sử chăm sóc của Mimi", null, null);
        assertThat(history.path("stage").asText()).isEqualTo("CARE_HISTORY");
        assertThat(history.path("draft").isNull()).isTrue();
        var returned = turn(s, history, "MESSAGE", "chốt lịch", null, null);
        assertThat(count(s)).isZero();
        assertThat(draftId(returned)).isEqualTo(draftId(review));
        assertThat(turn(s, returned, "CONFIRM", null, null, draftId(returned)).path("booking").isObject()).isTrue();
    }

    @Test void sharedConversationKeepsAQuoteAndBookingProgressAcrossQuestions() {
        var s = newScenario("VETERINARIAN");
        var hello = turn(s,null,"MESSAGE","Chào shop ơi!",null,null);
        assertThat(hello.path("answer").asText()).contains("Chào bạn").doesNotContain("triệu chứng");
        var price = turn(s,hello,"MESSAGE","cat mong bao nhieu?",null,null);
        var hours = turn(s,price,"MESSAGE","Studio mở cửa mấy giờ?",null,null);
        assertThat(hours.path("answer").asText()).contains("08:00", "16:30");
        assertThat(hours.path("choices")).isEqualTo(price.path("choices"));
        var slots = turn(s,hours,"MESSAGE","Vậy đặt cho Mimi sáng mai nhé",null,null);
        assertThat(slots.path("slots")).isNotEmpty();
        var aside = turn(s,slots,"MESSAGE","Hotline studio là gì?",null,null);
        assertThat(aside.path("slots")).isEqualTo(slots.path("slots"));
        var review = turn(s,aside,"SLOT",null,UUID.fromString(aside.at("/slots/0/id").asText()),null);
        assertThat(review.at("/draft/items/0/name").asText()).isEqualTo("Cắt móng");
        var after = turn(s,review,"MESSAGE","Cảm ơn bạn",null,null);
        assertThat(draftId(after)).isEqualTo(draftId(review));
        var saved = json(send(HttpMethod.GET,"/api/v1/ai/booking-chat/"+after.path("conversationId").asText(),s.customer().token(),null)).path("data");
        assertThat(saved.path("messages")).isEqualTo(after.path("messages"));
        assertThat(saved.path("messages").toString()).contains("/#gio-cham-soc", "/#dich-vu");
        assertThat(count(s)).isZero();
        var symptoms = turn(s,after,"MESSAGE","Mèo bị ói",null,null);
        assertThat(symptoms.path("stage").asText()).isEqualTo("TRIAGE");
        assertThat(symptoms.path("draft").isNull()).isTrue();
    }

    @Test void namedComboKeepsDateAndPetAcrossTimeChangesAndReset() {
        var s = newScenario("VETERINARIAN");
        // The shared fixture uses legacy half-hours. A 45-minute combo needs current 15-minute slots.
        jdbc.update("""
                with halves as (
                    update time_slots set end_time=start_time + interval '15 minutes'
                    where schedule_id in (select id from schedules where staff_id=? and work_date=?)
                    returning schedule_id, end_time
                )
                insert into time_slots(schedule_id,start_time,end_time)
                select schedule_id,end_time,end_time + interval '15 minutes' from halves
                """, s.staffId(), s.date());
        var first = turn(s,null,"MESSAGE","Đặt lịch Combo vệ sinh toàn diện cho Mimi lúc 9 giờ sáng ngày " + s.date(),null,null);
        assertThat(first.at("/draft/slot/startTime").asText()).as(first.toString()).startsWith(s.date() + "T09:00");
        var changed = turn(s,first,"MESSAGE","Đổi sang 8 giờ sáng",null,null);
        assertThat(changed.at("/draft/slot/startTime").asText()).startsWith(s.date() + "T08:00");
        assertThat(changed.at("/draft/petId")).isEqualTo(first.at("/draft/petId"));
        assertThat(changed.at("/draft/items")).isEqualTo(first.at("/draft/items"));
        var reset = turn(s,changed,"MESSAGE","Bắt đầu lại",null,null);
        assertThat(reset.path("stage").asText()).isEqualTo("START");
        assertThat(count(s)).isZero();
    }

    @Test void greetingAndTwoServicesLeadToOneSequentialBookingAfterChangingTheTime() {
        var s=newScenario("VETERINARIAN");
        var greeting=turn(s,null,"MESSAGE","Chào shop!",null,null);
        assertThat(greeting.path("answer").asText()).contains("Chào bạn");
        var tomorrow=turn(s,greeting,"MESSAGE","Cho Mimi tắm với cắt móng chiều mai",null,null);
        var morning=turn(s,tomorrow,"MESSAGE","Đổi sang sáng nhé",null,null);
        assertThat(morning.path("slots")).isNotEmpty();
        var review=turn(s,morning,"SLOT",null,UUID.fromString(morning.at("/slots/0/id").asText()),null);
        assertThat(review.at("/draft/items")).extracting(v -> v.path("name").asText())
                .containsExactly("Tắm vệ sinh","Cắt móng");
        assertThat(review.at("/draft/durationMinutes").asInt()).isEqualTo(90);
        assertThat(review.at("/draft/subtotal").decimalValue()).isEqualByComparingTo("250000");
        assertThat(count(s)).isZero();
        var booked=turn(s,review,"CONFIRM",null,null,draftId(review));
        assertThat(booked.at("/booking/items")).hasSize(2);
        assertThat(booked.at("/booking/items/0/endTime")).isEqualTo(booked.at("/booking/items/1/startTime"));
        assertThat(booked.at("/booking/totalAmount").decimalValue()).isEqualByComparingTo("250000");
        assertThat(count(s)).isOne();
    }

    @Test void togglingAComboReplacesCoveredServicesAndEmergencyInterruptsAReadyDraft() {
        var s=newScenario("VETERINARIAN");
        UUID nail=UUID.fromString("ca4e1000-0000-4000-8000-000000000004");
        UUID combo=UUID.fromString("ca4e1000-0000-4000-8000-000000000015");
        var menu=turn(s,null,"START",null,null,null);
        var one=turn(s,menu,"TOGGLE_SERVICE",null,nail,null);
        var both=turn(s,one,"TOGGLE_SERVICE",null,combo,null);
        assertThat(both.path("choices")).filteredOn(v->v.path("selected").asBoolean()).hasSize(1)
                .allMatch(v->v.path("id").asText().equals(combo.toString()));
        assertThat(both.path("choices")).anyMatch(v->v.path("id").asText().equals(nail.toString()) && v.path("included").asBoolean());
        var date=turn(s,both,"DONE_SERVICES",null,null,null);
        assertThat(date.path("stage").asText()).isEqualTo("DATE");
        var edit=turn(s,date,"EDIT_SERVICES",null,null,null);
        var empty=turn(s,edit,"TOGGLE_SERVICE",null,combo,null);
        assertThat(empty.path("choices")).noneMatch(v->v.path("selected").asBoolean() || v.path("included").asBoolean());
        var pending=draft(s);
        var urgent=turn(s,pending,"MESSAGE","Mimi đang khó thở, đặt lịch tắm giúp tôi",null,null);
        assertThat(urgent.path("stage").asText()).isEqualTo("TRIAGE");
        assertThat(urgent.path("draft").isNull()).isTrue();
        assertThat(urgent.path("slots")).isEmpty();
        turn(s,urgent,"MESSAGE","chốt lịch",null,null);
        assertThat(count(s)).isZero();
    }

    @Test void aSavedSingleServiceDraftFromBeforeMultiSelectCanBeResumed() {
        var s=newScenario("STAFF");
        var review=draft(s);
        jdbc.update("""
                update booking_chat_sessions set state=((state::jsonb - 'serviceIds' #- '{draft,items}') ||
                  jsonb_build_object('serviceId', state::jsonb->'serviceIds'->0))::text where id=?
                """,UUID.fromString(review.path("conversationId").asText()));
        var refreshed=turn(s,review,"CONFIRM",null,null,draftId(review));
        assertThat(refreshed.at("/draft/items")).hasSize(1);
        assertThat(count(s)).isZero();
        var result=turn(s,refreshed,"CONFIRM",null,null,draftId(refreshed));
        assertThat(result.at("/booking/items")).hasSize(1);
    }

    @Test void collectsFourFieldsBeforeAvailabilityAndCreatesOnlyAfterExplicitConfirmation() {
        var s=newScenario("STAFF");
        var first=turn(s,null,"START",null,null,null);
        assertThat(first.path("tools").toString()).contains("get_user_pets").doesNotContain("get_services","find_available_slots");
        assertThat(first.path("choices").size()).isZero();
        assertThat(first.path("petId").asText()).isEqualTo(s.petId().toString());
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
