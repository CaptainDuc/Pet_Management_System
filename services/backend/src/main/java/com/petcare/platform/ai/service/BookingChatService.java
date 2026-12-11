package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.booking.dto.*;
import com.petcare.platform.booking.service.BookingService;
import com.petcare.platform.common.exception.*;
import com.petcare.platform.loyalty.service.LoyaltyService;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.schedule.service.ScheduleService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.petcare.platform.ai.service.BookingChatLanguage.*;

@Service
@RequiredArgsConstructor
public class BookingChatService {
    private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PetRepository pets;
    private final CareServiceRepository services;
    private final ScheduleService schedules;
    private final BookingService bookings;
    private final LoyaltyService loyalty;
    private final CareHistoryChat history;
    private final AiChatOrchestrator care;
    private final TriageClassifier triage = new TriageClassifier();
    private final ClinicFaq faq = new ClinicFaq();

    public static class DraftUnavailable extends RuntimeException {
        public DraftUnavailable(Throwable cause) { super(cause); }
    }
    private record Session(UUID id, long revision, State state, String lastRequest, String lastResponse, Instant expiresAt) {}

    private Session lock(UUID user, UUID id) {
        return jdbc.query("SELECT * FROM booking_chat_sessions WHERE id=? AND customer_id=? FOR UPDATE",
                (rs,i)->new Session(rs.getObject("id",UUID.class),rs.getLong("revision"),decode(rs.getString("state"),State.class),
                        rs.getString("last_request_id"),rs.getString("last_response"),rs.getTimestamp("expires_at").toInstant()),id,user)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Conversation",id));
    }
    private <T> T decode(String value, Class<T> type) {
        try { return json.readerFor(type).without(com.fasterxml.jackson.databind.DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE).readValue(value); }
        catch (Exception ex) { throw new IllegalStateException("Invalid chat data",ex); }
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception ex) { throw new IllegalStateException("Cannot save chat",ex); }
    }
    private List<Pet> getUserPets(UUID user, List<String> tools) {
        tools.add("get_user_pets");
        return pets.findByOwnerIdAndActiveTrue(user).stream().sorted(Comparator.comparing(Pet::getName)).toList();
    }
    private List<CareService> getServices(List<String> tools) {
        tools.add("get_services");
        return services.findAll().stream().filter(CareService::isActive).filter(v -> !ClinicFaq.isClinicalService(v.getName())).sorted(Comparator.comparing(CareService::getName)).toList();
    }
    private List<Slot> findSlots(State s, List<String> tools) {
        if(s.petId==null || s.serviceIds.isEmpty() || s.date==null || s.period==null) return List.of();
        tools.add("find_available_slots");
        return schedules.availableSlots(s.date,null,s.serviceIds,false,s.petId).staff().stream()
                .flatMap(staff->staff.slots().stream().filter(slot->slot.available() && slot.startTime().toInstant().isAfter(Instant.now()))
                        .map(slot->new Slot(slot.slotId(),staff.staffId(),staff.staffName(),slot.startTime(),slot.endTime())))
                .sorted(Comparator.comparing(Slot::startTime).thenComparing(Slot::staffName,Comparator.nullsLast(String::compareTo)))
                .toList();
    }
    private Draft prepare(State s, Pet pet, List<CareService> catalog, Slot slot, UUID user, List<String> tools) {
        tools.add("prepare_booking_draft");
        int percent=loyalty.getDiscountPercent(loyalty.getOrCreateAccount(user).getTier());
        var items=BookingChatSelection.selected(s.serviceIds,catalog).stream()
                .map(v -> new DraftItem(v.getId(),v.getName(),v.getBasePrice(),v.getDurationMinutes())).toList();
        BigDecimal subtotal=items.stream().map(DraftItem::price).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal discount=subtotal.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100),0,RoundingMode.HALF_UP);
        String names=String.join(" + ",items.stream().map(DraftItem::name).toList());
        return new Draft(UUID.randomUUID(),pet.getId(),pet.getName(),items.getFirst().serviceId(),names,slot,
                subtotal,discount,subtotal.subtract(discount),items.stream().mapToInt(DraftItem::minutes).sum(),
                pet.getNotes(),Instant.now().plusSeconds(600),items);
    }

    @Transactional
    public Response turn(UUID user, Request request) {
        boolean fromCare = "FROM_CARE".equals(request.action());
        if (fromCare && request.conversationId()!=null)
            throw new BusinessException("Hãy mở cuộc đặt lịch riêng cho yêu cầu từ tư vấn.");
        Session session;
        if(request.conversationId()==null) {
            if(!fromCare && !Set.of("START","MESSAGE").contains(request.action())) throw new BusinessException("Vui lòng mở cuộc trò chuyện trước.");
            UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO booking_chat_sessions(id,customer_id,expires_at) VALUES (?,?,now()+interval '24 hours')",id,user);
            session=lock(user,id);
        } else session=lock(user,request.conversationId());
        if(request.requestId().equals(session.lastRequest()) && session.lastResponse()!=null) return decode(session.lastResponse(),Response.class);
        State s=session.state();
        boolean message = "MESSAGE".equals(request.action()) || fromCare;
        if (message && (request.message()==null || request.message().isBlank())) throw new BusinessException("Bạn nhập nội dung tin nhắn nhé.");
        boolean emergency = message && "emergency".equals(triage.evaluate(request.message(),null,null,0,false).urgency());
        boolean emergencyInquiry = message && ClinicFaq.asksEmergency(request.message());
        boolean vetRequest = emergencyInquiry || (message && ClinicFaq.requestsVetService(request.message(), true));
        if(s.bookingId!=null && (!message || confirms(request.message())) && !emergency && !vetRequest) return finish(session,request,"Lịch đã được tạo. Bạn có thể xem chi tiết hoặc mở cuộc trò chuyện mới để đặt lịch khác.",List.of(),List.of(),bookings.get(user,s.bookingId),List.of());
        if(session.expiresAt().isBefore(Instant.now())) throw new ConflictException("CHAT_EXPIRED: Vui lòng mở cuộc trò chuyện mới.");
        if(request.conversationId()!=null && (request.revision()==null || request.revision()!=session.revision()))
            throw new ConflictException("CHAT_CHANGED: Cuộc trò chuyện đã thay đổi. Vui lòng cập nhật trước khi tiếp tục.");
        List<String> tools=new ArrayList<>();
        List<Pet> owned=getUserPets(user,tools);
        if (s.petId != null && owned.stream().noneMatch(p -> p.getId().equals(s.petId))) {
            s.petId = null;
            s.careConversationId = null;
            invalidate(s);
        }
        if (s.petId == null && owned.size() == 1 && session.revision() == 0) s.petId = owned.getFirst().getId();
        if(request.message()!=null && !request.message().isBlank()) s.messages.add(new Message("user",request.message().trim()));
        if (emergency || vetRequest) {
            s.careConversationId=null;
            s.historyQuestion=null;
            invalidate(s); s.serviceIds.clear(); s.period=null; s.date=null; s.minute=null; s.untilMinute=null; s.awaiting="TRIAGE";
            String reply = emergencyInquiry ? ClinicFaq.EMERGENCY_INFO : ClinicFaq.VET_REFERRAL;
            return finish(session,request,emergency ? ClinicFaq.EMERGENCY : reply,List.of(),List.of(),null,tools);
        }
        if (message) {
            String social = socialReply(request.message());
            if (social != null) return aside(session, request, social, List.of(), tools);
        }
        String question = s.historyQuestion;
        if (message && CareHistoryChat.asked(request.message())) {
            question = request.message();
            if (request.choiceId() != null && "MESSAGE".equals(request.action())) {
                var chosen = owned.stream().filter(p -> p.getId().equals(request.choiceId())).findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Pet", request.choiceId()));
                return historyReply(session, request, user, owned, question, chosen, tools);
            }
            return historyReply(session, request, user, owned, question, CareHistoryChat.resolve(question, owned, s.petId), tools);
        }
        if (question != null && "PET".equals(request.action())) {
            var chosen = owned.stream().filter(p -> p.getId().equals(request.choiceId())).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Pet", request.choiceId()));
            return historyReply(session, request, user, owned, question, chosen, tools);
        }
        if (question != null && message) {
            String reply = fold(request.message()).replaceFirst("^(?:chon |cho )?(?:be )?", "").replaceFirst("( nhe| a)?[.!?]*$", "");
            var chosen = owned.stream().filter(p -> reply.equals(fold(p.getName()))).toList();
            if (!chosen.isEmpty()) return historyReply(session, request, user, owned, question,
                    chosen.size() == 1 ? chosen.getFirst() : null, tools);
            if (reply.matches("[1-9][0-9]?")) {
                int index = Integer.parseInt(reply) - 1;
                return historyReply(session, request, user, owned, question, index < owned.size() ? owned.get(index) : null, tools);
            }
        }
        List<CareService> catalog=getServices(tools);
        if ("MESSAGE".equals(request.action())) {
            String text = request.message();
            boolean symptoms = triage.looksLikeSymptoms(text);
            boolean careQuestion = CareIntentClassifier.isCareQuestion(text) &&
                    (fold(text).matches(".*\\b(nen|tai sao|lam sao|the nao|an gi|thuoc|bao quan|can chu y|co can|duoc khong|bao lau mot lan|dinh duong|thuc an|nuoc uong|uong nuoc|khay cat)\\b.*"))
                    && !fold(text).matches(".*\\b(dat|book|chon gio)\\b.*");
            if (symptoms || s.careConversationId != null || CareIntentClassifier.asksForTreatment(text) || careQuestion) {
                var reply = care.respond(user, text, s.careConversationId, s.petId);
                if ("triage".equals(reply.get("mode"))) {
                    invalidate(s);
                    s.awaiting = "TRIAGE";
                    s.careConversationId = reply.get("urgency") == null ? (UUID) reply.get("conversationId") : null;
                    return finish(session,request,(String) reply.get("answer"),List.of(),List.of(),null,tools,"TRIAGE",links(reply));
                }
                s.careConversationId = null;
                if ("care".equals(reply.get("mode"))) tools.add("public_care");
                if (!"booking".equals(reply.get("mode")))
                    return aside(session,request,(String) reply.get("answer"),links(reply),tools);
            }
        }
        if ("MESSAGE".equals(request.action()) && !CareIntentClassifier.asksForTreatment(request.message())) {
            var quote = ClinicFaq.priceQuote(request.message(), catalog);
            if (quote.isPresent()) {
                var price = quote.get();
                s.historyQuestion = null;
                var choices = (price.options().isEmpty() ? price.selected() : price.options()).stream()
                        .map(v -> new Choice(v.getId(), "Đặt lịch " + v.getName(), "", "MESSAGE")).toList();
                return finish(session, request, price.answer(), choices, List.of(), null, tools, "PRICE",
                        List.of(new Source(ClinicFaq.CATALOG.get("header"), ClinicFaq.CATALOG.get("sourceUrl"))));
            }
            var info = faq.answer(request.message(),catalog);
            if (info.isPresent()) return aside(session,request,(String)info.get().get("answer"),links(info.get()),tools);
        }
        if (s.bookingId != null) return finish(session,request,"Lịch đã được tạo. Bạn có thể mở cuộc trò chuyện mới để đặt lịch khác.",List.of(),List.of(),bookings.get(user,s.bookingId),tools);
        s.historyQuestion = null;
        boolean reviewPrevious = false;
        if (fromCare) {
            if (request.choiceId()!=null && owned.stream().noneMatch(p -> p.getId().equals(request.choiceId())))
                throw new ResourceNotFoundException("Pet", request.choiceId());
            s.petId=request.choiceId();
            if (request.previousQuestion()!=null) {
                var timing=parse(request.previousQuestion(),LocalDate.now(ZONE));
                if (timing.error()==null) {
                    s.date=timing.date(); s.period=timing.period();
                    s.minute=timing.minute(); s.untilMinute=timing.untilMinute();
                }
            }
            if (request.serviceIds()!=null && !request.serviceIds().isEmpty()) {
                var previous=BookingChatSelection.selected(request.serviceIds(),catalog);
                previous.forEach(item -> BookingChatSelection.add(s.serviceIds,item,catalog));
                reviewPrevious=request.serviceIds().size()>1 || previous.size()!=request.serviceIds().size();
            }
        }
        boolean greeting="START".equals(request.action());
        String welcome=greeting && session.revision()==0 ? "Chào bạn! " + HELP + " " : "";
        if(owned.isEmpty()) { s.petId=null; s.draft=null; return finish(session,request,welcome+"Bạn thêm hồ sơ chó hoặc mèo trong mục Thú cưng trước, rồi quay lại đặt lịch nhé.",List.of(),List.of(),null,tools); }
        if(catalog.isEmpty()) return finish(session,request,"Cơ sở chưa có dịch vụ khả dụng. Bạn liên hệ cơ sở để được hỗ trợ nhé.",List.of(),List.of(),null,tools);
        if(owned.stream().noneMatch(p->p.getId().equals(s.petId))) { s.petId=null; s.draft=null; }
        if(s.serviceIds.removeIf(id -> catalog.stream().noneMatch(v -> v.getId().equals(id)))) {
            invalidate(s);
            return serviceMenu(session,request,catalog,tools,"Một dịch vụ vừa ngừng nhận lịch. Bạn kiểm tra lại lựa chọn nhé. ");
        }
        String autoPet=welcome;
        if (greeting && session.revision()==0 && owned.size()==1) autoPet+="Mình chọn bé "+owned.getFirst().getName()+" trong hồ sơ của bạn. ";
        if(greeting) {
            if(s.draft!=null) return finish(session,request,welcome+"Bạn có thể kiểm tra bản nháp hoặc chỉnh dịch vụ bên dưới.",List.of(),List.of(),null,tools);
            return suggest(session,request,user,owned,catalog,tools,autoPet);
        }
        boolean confirm="CONFIRM".equals(request.action()) || ("MESSAGE".equals(request.action()) && confirms(request.message()));
        if (confirm && s.draft != null && session.lastResponse() != null
                && Set.of("CARE_HISTORY","PRICE").contains(decode(session.lastResponse(), Response.class).stage())) return draftResponse(session, request, tools);
        if(confirm && "TRIAGE".equals(s.awaiting))
            return finish(session,request,"Lượt đặt lịch đã dừng. Hãy ưu tiên đưa bé đến cơ sở thú y đang tiếp nhận.",List.of(),List.of(),null,tools);
        if(confirm) return confirm(session,request,user,owned,catalog,tools);
        if("MESSAGE".equals(request.action()) && fold(request.message()).matches("(huy|huy ban nhap|khong dat nua|thoi|dung dat lich)")) {
            invalidate(s); s.serviceIds.clear(); s.date=null; s.period=null; s.minute=null; s.untilMinute=null;
            return serviceMenu(session,request,catalog,tools,"Mình đã bỏ bản nháp, chưa tạo lịch nào. ");
        }
        if("PET".equals(request.action())) {
            if(owned.stream().noneMatch(p->p.getId().equals(request.choiceId()))) throw new ResourceNotFoundException("Pet",request.choiceId());
            s.petId=request.choiceId(); s.careConversationId=null; invalidate(s);
        } else if("EDIT_SERVICES".equals(request.action())) {
            invalidate(s);
            return serviceMenu(session,request,catalog,tools,"");
        } else if("SERVICE".equals(request.action()) || "TOGGLE_SERVICE".equals(request.action())) {
            var item=catalog.stream().filter(p->p.getId().equals(request.choiceId())).findFirst()
                    .orElseThrow(()->new ResourceNotFoundException("Service",request.choiceId()));
            invalidate(s);
            if("TOGGLE_SERVICE".equals(request.action())) {
                if(!s.serviceIds.remove(item.getId())) BookingChatSelection.add(s.serviceIds,item,catalog);
                return serviceMenu(session,request,catalog,tools,"");
            }
            s.serviceIds.clear(); s.serviceIds.add(item.getId());
        } else if("SLOT".equals(request.action())) {
            if(s.offers.stream().noneMatch(o->o.id().equals(request.choiceId()))) throw new ConflictException("Khung giờ chưa được đề xuất. Bạn chọn lại nhé.");
            Slot selected=findSlots(s,tools).stream().filter(o->o.id().equals(request.choiceId())).findFirst().orElse(null);
            if(selected==null) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Khung giờ vừa hết chỗ. "); }
            s.draft=prepare(s,pet(s,owned),catalog,selected,user,tools); s.awaiting="CONFIRM";
            return draftResponse(session,request,tools);
        } else if(message) {
            String text=request.message();
            if(fold(text).startsWith("khong ") || fold(text).matches(".*\\bkhong (chon|phai|muon)\\b.*")) {
                invalidate(s);
                var unwanted=BookingChatSelection.mentions(text,catalog);
                if(!unwanted.services().isEmpty()) {
                    unwanted.services().forEach(v -> s.serviceIds.remove(v.getId()));
                    return serviceMenu(session,request,catalog,tools,"Mình đã cập nhật dịch vụ. ");
                }
                if(owned.stream().anyMatch(p->names(text,p.getName()))) s.petId=null;
                var rejected=parse(text,LocalDate.now(ZONE));
                if(rejected.dateMentioned()) s.date=null;
                s.period=null; s.minute=null; s.untilMinute=null;
                return suggest(session,request,user,owned,catalog,tools,"Mình bỏ lựa chọn vừa từ chối để tránh đặt nhầm. ");
            }
            // A number refers only to the choices most recently presented by this conversation.
            var number=java.util.regex.Pattern.compile("^(?:chon |lay |khung |gio )?([1-9][0-9]?)$").matcher(fold(text));
            var last = session.lastResponse() == null ? null : decode(session.lastResponse(), Response.class);
            if (last != null && "PRICE".equals(last.stage()) && (request.choiceId() != null || number.matches())) {
                UUID chosen = request.choiceId();
                if (chosen == null) {
                    int index = Integer.parseInt(number.group(1)) - 1;
                    if (index < last.choices().size()) chosen = last.choices().get(index).id();
                }
                UUID id = chosen;
                if (id == null || last.choices().stream().noneMatch(c -> c.id().equals(id)))
                    return finish(session, request, "Bạn chọn dịch vụ theo tên bên dưới nhé.", last.choices(), List.of(), null, tools, "PRICE");
                if (catalog.stream().noneMatch(v -> v.getId().equals(id)))
                    return serviceMenu(session,request,catalog,tools,"Dịch vụ vừa ngừng nhận lịch. ");
                invalidate(s);
                s.serviceIds.clear();
                s.serviceIds.add(id);
            } else if(number.matches() && s.awaiting!=null) {
                int index=Integer.parseInt(number.group(1))-1;
                if("PET".equals(s.awaiting) && index<owned.size()) { s.petId=owned.get(index).getId(); invalidate(s); }
                else if("SERVICE".equals(s.awaiting) && index<catalog.size()) { BookingChatSelection.add(s.serviceIds,catalog.get(index),catalog); invalidate(s); }
                else if("SLOT".equals(s.awaiting) && index<s.offers.size()) {
                    UUID choice=s.offers.get(index).id();
                    Slot selected=findSlots(s,tools).stream().filter(o->o.id().equals(choice)).findFirst().orElse(null);
                    if(selected!=null) { s.draft=prepare(s,pet(s,owned),catalog,selected,user,tools); s.awaiting="CONFIRM"; return draftResponse(session,request,tools); }
                    invalidate(s);
                }
            } else {
                invalidate(s);
                var petMatches=owned.stream().filter(p->names(text,p.getName())).toList();
                UUID priorPet=s.petId;
                if(petMatches.size()==1) s.petId=petMatches.getFirst().getId();
                else if(petMatches.size()>1) s.petId=null;
                else {
                    var named=java.util.regex.Pattern.compile("(?:doi (?:sang )?be|be ten|cho be|cho)\\s+([a-z0-9]+)").matcher(fold(text));
                    if(named.find() && !Set.of("be","cho","meo","toi","minh","di","vao","ngay","buoi").contains(named.group(1))) s.petId=null;
                }
                var mentions=BookingChatSelection.mentions(text,catalog);
                if(fromCare && priorPet!=null && !Objects.equals(priorPet,s.petId)) {
                    s.serviceIds.clear();
                    reviewPrevious=false;
                }
                boolean serviceMentioned=!mentions.services().isEmpty();
                String q=fold(text);
                if (!serviceMentioned && q.matches(".*\\b(dat|book|hen)\\b.*") && last != null) {
                    if ("PRICE".equals(last.stage()) && !last.choices().isEmpty()) {
                        if (last.choices().size() > 1) return finish(session,request,"Bạn muốn đặt dịch vụ nào trong báo giá?",last.choices(),List.of(),null,tools,"PRICE");
                        UUID id = last.choices().getFirst().id();
                        s.serviceIds.clear();
                        if (catalog.stream().anyMatch(v -> v.getId().equals(id))) s.serviceIds.add(id);
                    } else if ("CARE_HISTORY".equals(last.stage()) && q.contains("dat lai") && s.historyPetId != null
                            && (petMatches.isEmpty() || s.historyPetId.equals(s.petId))) {
                        s.petId = s.historyPetId;
                        s.serviceIds.clear();
                        BookingChatSelection.selected(s.historyServiceIds,catalog).forEach(v -> BookingChatSelection.add(s.serviceIds,v,catalog));
                    }
                }
                boolean mixedEdit = (q.matches(".*\\b(bo|go|bot)\\b.*\\b(them|giu)\\b.*")
                        || q.matches(".*\\b(doi|thay)\\b.*\\b(sang|bang|thanh)\\b.*")) && mentions.services().size()>1;
                if(serviceMentioned && !mixedEdit) {
                    if(q.matches("^(bo|go|bot)\\b.*")) mentions.services().forEach(v -> s.serviceIds.remove(v.getId()));
                    else {
                        boolean adding=q.matches(".*\\b(them|kem|giu|nua)\\b.*") || q.matches("^(va|voi)\\b.*");
                        if(!adding) s.serviceIds.clear();
                        mentions.services().forEach(v -> BookingChatSelection.add(s.serviceIds,v,catalog));
                    }
                }
                var details=parse(text,LocalDate.now(ZONE));
                if(details.error()!=null && Set.of("AFTERNOON","NOON","EVENING").contains(s.period==null?"":s.period)) {
                    details=parse(text+" buổi "+("AFTERNOON".equals(s.period)?"chiều":"NOON".equals(s.period)?"trưa":"tối"),LocalDate.now(ZONE));
                }
                if(details.dateMentioned()) s.date=details.date();
                if(details.timeMentioned()) { s.period=details.period(); s.minute=details.minute(); s.untilMinute=details.untilMinute(); }
                if(details.error()!=null) {
                    if(details.timeMentioned()) { s.period=null; s.minute=null; s.untilMinute=null; }
                    return finish(session,request,details.error(),List.of(),List.of(),null,tools);
                }
                if(s.petId!=null && (mixedEdit || mentions.clarify() || q.contains("doi dich vu") || q.contains("dich vu khac")))
                    return serviceMenu(session,request,catalog,tools,"Bạn chọn lại các dịch vụ muốn đặt nhé. ");
                if(reviewPrevious && !serviceMentioned)
                    return serviceMenu(session,request,catalog,tools,"Bạn kiểm tra các dịch vụ còn nhận đặt từ lần trước, rồi chọn những món muốn làm lại nhé. ");
                if(!fromCare && petMatches.isEmpty() && !serviceMentioned && !details.dateMentioned() && !details.timeMentioned()
                        && s.petId!=null && !s.serviceIds.isEmpty() && s.date!=null && s.period!=null) {
                    s.awaiting="CLARIFY";
                    return finish(session,request,"Mình chưa rõ thông tin bạn muốn đổi. Bạn nhắn tên bé, tên dịch vụ, ngày hoặc buổi/giờ cụ thể giúp mình nhé; bản nháp cũ đã được bỏ để tránh đặt nhầm.",List.of(),List.of(),null,tools);
                }
            }
        }
        return suggest(session,request,user,owned,catalog,tools,autoPet);
    }
    private Response historyReply(Session session, Request request, UUID user, List<Pet> owned,
                                  String question, Pet target, List<String> tools) {
        if (owned.isEmpty()) return finish(session, request, "Bạn chưa có hồ sơ thú cưng để tra lịch sử chăm sóc.",
                List.of(), List.of(), null, tools, "CARE_HISTORY");
        if (target == null) {
            session.state().historyQuestion = question;
            session.state().historyPetId = null;
            session.state().historyServiceIds = List.of();
            var choices = owned.stream().map(p -> new Choice(p.getId(), p.getName(), p.getSpecies(), "PET")).toList();
            return finish(session, request, "Bạn muốn xem ghi nhận của bé nào?", choices, List.of(), null, tools, "CARE_HISTORY");
        }
        tools.add("get_care_history");
        session.state().historyQuestion = null;
        var summary = history.summary(user, target, question);
        session.state().historyPetId = target.getId();
        session.state().historyServiceIds = summary.serviceIds();
        var choices = summary.serviceIds().isEmpty() || session.state().bookingId != null ? List.<Choice>of()
                : List.of(new Choice(target.getId(), "Đặt lại dịch vụ cho " + target.getName(), "", "MESSAGE"));
        return finish(session, request, summary.answer(), choices, List.of(), null, tools, "CARE_HISTORY");
    }

    private void invalidate(State s) { s.draft=null; s.offers=new ArrayList<>(); }
    private Pet pet(State s,List<Pet> owned) { return owned.stream().filter(p->p.getId().equals(s.petId)).findFirst().orElseThrow(); }
    private Response serviceMenu(Session session,Request request,List<CareService> catalog,List<String> tools,String prefix) {
        var state=session.state();
        state.awaiting="SERVICE";
        var selected=BookingChatSelection.selected(state.serviceIds,catalog);
        var covered=new HashSet<UUID>();
        selected.forEach(item -> covered.addAll(item.coveredServiceIds()));
        var choices=catalog.stream().map(v -> new Choice(v.getId(),v.getName(),
                v.getBasePrice().toPlainString()+" đ · "+v.getDurationMinutes()+" phút","SERVICE",
                state.serviceIds.contains(v.getId()),covered.contains(v.getId()))).toList();
        String selectedText=selected.isEmpty() ? "Bạn muốn chọn những dịch vụ nào cho bé?"
                : "Đã chọn "+String.join(" + ",selected.stream().map(CareService::getName).toList())+". Bạn có thể chọn thêm hoặc tiếp tục.";
        return finish(session,request,prefix+selectedText,choices,List.of(),null,tools);
    }
    private Response suggest(Session session,Request request,UUID user,List<Pet> owned,List<CareService> catalog,List<String> tools,String prefix) {
        State s=session.state();
        if(s.petId==null) { s.awaiting="PET"; return finish(session,request,prefix+"Bạn muốn đặt lịch cho bé nào?",owned.stream().map(p->new Choice(p.getId(),p.getName(),p.getSpecies(),"PET")).toList(),List.of(),null,tools); }
        if(s.serviceIds.isEmpty()) return serviceMenu(session,request,catalog,tools,prefix);
        if(s.date==null) { s.awaiting="DATE"; return finish(session,request,prefix+"Bạn muốn đặt ngày nào"+(s.period==null?" và vào buổi sáng, chiều hay một giờ cụ thể":"")+"?",List.of(),List.of(),null,tools); }
        if(s.date.isBefore(LocalDate.now(ZONE)) || s.date.isAfter(LocalDate.now(ZONE).plusDays(13))) { s.date=null; invalidate(s); return finish(session,request,"Ngày đã nằm ngoài khoảng đặt lịch 14 ngày. Bạn chọn lại ngày giúp mình nhé.",List.of(),List.of(),null,tools); }
        if(s.period==null) { s.awaiting="TIME"; return finish(session,request,prefix+"Ngày "+s.date.format(DATE)+", bạn muốn buổi sáng, chiều hay giờ nào cụ thể? Bạn cũng có thể chọn ‘giờ nào cũng được’.",List.of(),List.of(),null,tools); }
        List<Slot> all=findSlots(s,tools);
        List<Slot> matches=all.stream().filter(o->inPeriod(s.period,s.minute,s.untilMinute,o.startTime().toLocalTime())).toList();
        if("TIME".equals(s.period) && matches.size()==1) { s.draft=prepare(s,pet(s,owned),catalog,matches.getFirst(),user,tools); s.awaiting="CONFIRM"; return draftResponse(session,request,tools); }
        List<Slot> options=matches.isEmpty()?all:matches;
        if(matches.isEmpty() && s.minute!=null) options=options.stream().sorted(Comparator.comparingInt(o->Math.abs(o.startTime().getHour()*60+o.startTime().getMinute()-s.minute))).toList();
        if(!"TIME".equals(s.period) || matches.isEmpty()) {
            Map<OffsetDateTime,Slot> hours=new LinkedHashMap<>();
            options.forEach(o->hours.putIfAbsent(o.startTime(),o));
            options=new ArrayList<>(hours.values());
        }
        s.offers=options.stream().limit(3).toList(); s.awaiting="SLOT";
        String answer=s.offers.isEmpty()?"Ngày "+s.date.format(DATE)+" chưa có giờ phù hợp còn trống. Bạn muốn đổi sang ngày nào?"
                :matches.isEmpty()?"Khung giờ bạn muốn hiện không còn chỗ phù hợp. Đây là các lựa chọn còn trống gần nhất trong ngày "+s.date.format(DATE)+"; bạn chọn một giờ nhé."
                :"Ngày "+s.date.format(DATE)+" có các khung giờ phù hợp sau. Bạn chọn một giờ và người phụ trách nhé.";
        return finish(session,request,prefix+answer,List.of(),s.offers,null,tools);
    }
    private Response draftResponse(Session session,Request request,List<String> tools) {
        Draft d=session.state().draft;
        String warning=d.careNotes()!=null && !d.careNotes().isBlank()?" Mình sẽ chuyển lưu ý trong hồ sơ của bé cho nhân viên.":"";
        return finish(session,request,"Mình đã chuẩn bị bản nháp cho "+d.petName()+". Bạn kiểm tra thẻ bên dưới rồi bấm Xác nhận đặt lịch hoặc nhắn ‘chốt lịch’. Bản nháp chưa giữ chỗ."+warning,List.of(),List.of(),null,tools);
    }
    private Response confirm(Session session,Request request,UUID user,List<Pet> owned,List<CareService> catalog,List<String> tools) {
        State s=session.state(); Draft draft=s.draft;
        if(draft==null || !"CONFIRM".equals(s.awaiting)) return suggest(session,request,user,owned,catalog,tools,"Mình cần hoàn tất thông tin và hiển thị bản nháp trước khi xác nhận. ");
        if("CONFIRM".equals(request.action()) && !draft.id().equals(request.draftId())) throw new ConflictException("DRAFT_CHANGED: Vui lòng kiểm tra bản nháp mới nhất.");
        if(draft.expiresAt().isBefore(Instant.now())) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Bản nháp đã hết hạn. Mình kiểm tra lại giờ giúp bạn. "); }
        Slot current=findSlots(s,tools).stream().filter(o->o.id().equals(draft.slot().id())).findFirst().orElse(null);
        if(current==null) { invalidate(s); return suggest(session,request,user,owned,catalog,tools,"Giờ vừa được người khác đặt. "); }
        Draft fresh=prepare(s,pet(s,owned),catalog,current,user,tools);
        if(fresh.total().compareTo(draft.total())!=0 || fresh.subtotal().compareTo(draft.subtotal())!=0 || fresh.durationMinutes()!=draft.durationMinutes()
                || !Objects.equals(fresh.items(),draft.items()) || !Objects.equals(fresh.careNotes(),draft.careNotes()) || !sameSlot(current,draft.slot())) {
            s.draft=fresh; return finish(session,request,"Thông tin hoặc giá đã thay đổi. Bạn kiểm tra lại bản nháp mới rồi xác nhận nhé.",List.of(),List.of(),null,tools);
        }
        tools.add("confirm_booking");
        try {
            BookingResponse result=bookings.create(user,new CreateBookingRequest(draft.petId(),draft.careNotes(),null,
                    s.serviceIds.stream().map(id -> new BookingItemRequest(id,current.id(),null,current.staffId(),draft.careNotes())).toList(),
                    CreateBookingRequest.SchedulingMode.SEQUENTIAL));
            if(result.totalAmount().compareTo(draft.total())!=0) throw new DraftUnavailable(new IllegalStateException("Price changed"));
            s.bookingId=result.id(); s.draft=null; s.offers=List.of(); s.awaiting="COMPLETED";
            return finish(session,request,"Đặt lịch thành công. Mã lịch BK-"+result.id().toString().substring(0,8).toUpperCase(Locale.ROOT)+". Bạn có thể xem lịch hoặc thanh toán bên dưới.",List.of(),List.of(),result,tools);
        } catch(ConflictException | BusinessException ex) { throw new DraftUnavailable(ex); }
    }
    private boolean sameSlot(Slot a,Slot b) {
        return a.id().equals(b.id()) && a.staffId().equals(b.staffId())
                && Objects.equals(a.staffName(),b.staffName())
                && a.startTime().toInstant().equals(b.startTime().toInstant()) && a.endTime().toInstant().equals(b.endTime().toInstant());
    }
    private static List<Source> links(Map<String,Object> reply) {
        if (!(reply.get("sources") instanceof List<?> sources)) return List.of();
        return sources.stream().filter(Map.class::isInstance).map(item -> {
            Map<?,?> source = (Map<?,?>) item;
            Object url = source.get("sourceUrl") == null ? source.get("sourceFile") : source.get("sourceUrl");
            return new Source(Objects.toString(source.get("header"), Objects.toString(url, "")), Objects.toString(url, ""));
        }).toList();
    }

    private Response aside(Session session, Request request, String answer, List<Source> sources, List<String> tools) {
        var last = session.lastResponse() == null ? null : decode(session.lastResponse(), Response.class);
        return finish(session,request,answer,last == null ? List.of() : last.choices(),
                last == null ? List.of() : last.slots(),last == null ? null : last.booking(),tools,
                last == null ? "COLLECTING" : last.stage(),sources);
    }
    @Transactional
    public Response recover(UUID user,Request request) {
        Session session=lock(user,request.conversationId());
        if(session.state().bookingId!=null) return finish(session,request,"Lịch đã được tạo.",List.of(),List.of(),bookings.get(user,session.state().bookingId),List.of());
        if(request.revision()==null || request.revision()!=session.revision()) return decode(session.lastResponse(),Response.class);
        invalidate(session.state());
        List<String> tools=new ArrayList<>();
        return suggest(session,request,user,getUserPets(user,tools),getServices(tools),tools,"Lịch hoặc giá vừa thay đổi nên chưa tạo lịch. Mình kiểm tra lại các lựa chọn cho bạn. ");
    }
    @Transactional(readOnly=true)
    public Response get(UUID user,UUID id) {
        var values=jdbc.query("SELECT last_response FROM booking_chat_sessions WHERE id=? AND customer_id=? AND expires_at>now()",(rs,i)->rs.getString(1),id,user);
        if(values.isEmpty() || values.getFirst()==null) throw new ResourceNotFoundException("Conversation",id);
        Response response=decode(values.getFirst(),Response.class);
        if(response.booking()==null) return response;
        return new Response(response.conversationId(),response.revision(),OffsetDateTime.now(ZONE),response.stage(),response.answer(),
                response.choices(),response.slots(),response.draft(),bookings.get(user,response.booking().id()),response.messages(),response.tools(),response.petId());
    }
    private Response finish(Session session,Request request,String answer,List<Choice> choices,List<Slot> slots,BookingResponse booking,List<String> tools) {
        return finish(session,request,answer,choices,slots,booking,tools,
                session.state().awaiting==null?"COLLECTING":session.state().awaiting);
    }
    private Response finish(Session session,Request request,String answer,List<Choice> choices,List<Slot> slots,BookingResponse booking,List<String> tools,String stage) {
        return finish(session,request,answer,choices,slots,booking,tools,stage,List.of());
    }
    private Response finish(Session session,Request request,String answer,List<Choice> choices,List<Slot> slots,BookingResponse booking,List<String> tools,String stage,List<Source> sources) {
        State s=session.state(); s.messages.add(new Message("assistant",answer,
                tools.contains("get_care_history") ? "care_history" : tools.contains("public_care") ? "care" : null,sources));
        if(s.messages.size()>40) s.messages=new ArrayList<>(s.messages.subList(s.messages.size()-40,s.messages.size()));
        Response response=new Response(session.id(),session.revision()+1,OffsetDateTime.now(ZONE),stage,answer,choices,slots,
                Set.of("CARE_HISTORY","PRICE").contains(stage) ? null : s.draft,booking,List.copyOf(s.messages),List.copyOf(tools),s.petId);
        jdbc.update("UPDATE booking_chat_sessions SET revision=?,state=?,last_request_id=?,last_response=?,confirmed_booking_id=?,updated_at=now() WHERE id=?",
                response.revision(),encode(s),request.requestId(),encode(response),s.bookingId,session.id());
        return response;
    }
}
