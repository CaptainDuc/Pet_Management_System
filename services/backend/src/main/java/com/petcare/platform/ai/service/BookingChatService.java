package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.booking.dto.*;
import com.petcare.platform.booking.service.BookingService;
import com.petcare.platform.common.exception.*;
import com.petcare.platform.loyalty.service.LoyaltyService;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.common.security.SecurityUtils;
import org.springframework.security.access.AccessDeniedException;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.schedule.service.ScheduleService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import com.petcare.platform.servicecatalog.service.CatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import com.fasterxml.jackson.databind.JsonNode;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.ai.dto.Recommendation;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.petcare.platform.ai.service.BookingChatLanguage.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.Source.CHAT_RULE;
import static com.petcare.platform.ai.domain.RecommendationTracking.Source.CHAT_AGENT;
import static com.petcare.platform.ai.service.RecommendationRequestIdentity.sha256;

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
    private final AgentClient agent;
    private final ChatRecommendationWorkflow recommendations;
    private final ChatFeedback feedback;
    private final PetService petService;
    private final ChatRecommendations advice;
    private final ServiceSearch serviceSearch;
    @Value("${app.ai.agent-enabled:true}") private boolean agentEnabled;
    private final TriageClassifier triage = new TriageClassifier();
    private final ClinicFaq faq = new ClinicFaq();

    public static class DraftUnavailable extends RuntimeException {
        public DraftUnavailable(Throwable cause) { super(cause); }
    }
    private record Session(UUID id, long revision, State state, String initialRequest, String lastRequest,
                           byte[] lastHash, String lastResponse, Instant expiresAt, ChatRecommendationWorkflow.Turn turn) {}

    private Session lock(UUID user, UUID id, Request request) {
        return jdbc.query("SELECT * FROM booking_chat_sessions WHERE id=? AND customer_id=? FOR UPDATE",
                (rs,i)->new Session(rs.getObject("id",UUID.class),rs.getLong("revision"),decode(rs.getString("state"),State.class),
                        rs.getString("initial_request_id"),rs.getString("last_request_id"),rs.getBytes("last_request_hash"),
                        rs.getString("last_response"),rs.getTimestamp("expires_at").toInstant(),
                        recommendations.begin(user, id, request)),id,user)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Conversation",id));
    }

    private Session open(UUID user, Request request) {
        UUID id = UUID.randomUUID();
        int created = jdbc.update("""
                INSERT INTO booking_chat_sessions(id,customer_id,initial_request_id,expires_at)
                VALUES (?,?,?,now()+interval '24 hours')
                ON CONFLICT (customer_id,initial_request_id) WHERE initial_request_id IS NOT NULL DO NOTHING
                """, id, user, request.requestId());
        // Use a fresh READ COMMITTED snapshot after waiting for a concurrent opener.
        if (created == 0) id = jdbc.queryForObject("""
                SELECT id FROM booking_chat_sessions WHERE customer_id=? AND initial_request_id=?
                """, UUID.class, user, request.requestId());
        return lock(user, id, request);
    }

    private static String requestTag(String id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(id));
    }

    private Response replay(Session session, Request request) {
        if (session.expiresAt().isBefore(Instant.now()))
            throw new ConflictException("CHAT_EXPIRED: Vui lòng mở cuộc trò chuyện mới.");
        String id = request.requestId();
        if (id.equals(session.lastRequest())) {
            if (session.lastResponse() == null || !Arrays.equals(session.lastHash(), sha256(encode(request))))
                throw new ConflictException("CHAT_CHANGED: Mã yêu cầu đã được sử dụng.");
            var last = decode(session.lastResponse(), Response.class);
            return feedback.refresh(session.turn().customer, last, "START".equals(request.action()), last.booking());
        }
        if (session.revision() > 0 && id.equals(session.initialRequest()) || session.state().usedRequestIds.contains(requestTag(id))
                || (request.conversationId() == null ? session.revision() != 0
                    : request.revision() == null || request.revision() != session.revision()))
            throw new ConflictException("CHAT_CHANGED: Cuộc trò chuyện đã thay đổi. Vui lòng cập nhật trước khi tiếp tục.");
        return null;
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
        return available(s.date, s.serviceIds, s.petId);
    }

    private List<Slot> available(LocalDate date, List<UUID> ids, UUID petId) {
        return orderedSlots(schedules.availableSlots(date,null,ids,false,petId));
    }

    private List<Slot> orderedSlots(com.petcare.platform.schedule.dto.AvailableSlotsResponse response) {
        return response.staff().stream()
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
        if (s.budget != null && subtotal.subtract(discount).compareTo(s.budget) > 0)
            throw new BusinessException("Phương án vượt ngân sách đã chọn. Bạn đổi dịch vụ hoặc ngân sách nhé.");
        if (items.stream().mapToInt(DraftItem::minutes).sum() > (s.maxDurationMinutes == null ? 210 : s.maxDurationMinutes))
            throw new BusinessException("Phương án vượt thời gian tối đa đã chọn.");
        String names=String.join(" + ",items.stream().map(DraftItem::name).toList());
        return new Draft(UUID.randomUUID(),pet.getId(),pet.getName(),items.getFirst().serviceId(),names,slot,
                subtotal,discount,subtotal.subtract(discount),items.stream().mapToInt(DraftItem::minutes).sum(),
                pet.getNotes(),Instant.now().plusSeconds(600),items);
    }

    @Transactional
    public Response turn(UUID user, Request request) {
        try { RecommendationRequestIdentity.validateId(request.requestId()); }
        catch (IllegalArgumentException invalid) { throw new BusinessException("Mã yêu cầu không hợp lệ."); }
        boolean fromCare = "FROM_CARE".equals(request.action());
        if (fromCare && request.conversationId()!=null)
            throw new BusinessException("Hãy mở cuộc đặt lịch riêng cho yêu cầu từ tư vấn.");
        Session session;
        if(request.conversationId()==null) {
            if(!fromCare && !Set.of("START","MESSAGE").contains(request.action())) throw new BusinessException("Vui lòng mở cuộc trò chuyện trước.");
            session=open(user,request);
        } else session=lock(user,request.conversationId(),request);
        var prior = replay(session, request);
        if (prior != null) return prior;
        State s=session.state();
        boolean message = "MESSAGE".equals(request.action()) || fromCare;
        if ("PLAN".equals(request.action()) && s.bookingId != null) throw ChatPlan.changed();
        if (message && (request.message()==null || request.message().isBlank())) throw new BusinessException("Bạn nhập nội dung tin nhắn nhé.");
        boolean emergency = message && "emergency".equals(triage.evaluate(request.message(),null,null,0,false).urgency());
        boolean emergencyInquiry = message && ClinicFaq.asksEmergency(request.message());
        boolean vetRequest = emergencyInquiry || (message && ClinicFaq.requestsVetService(request.message(), true));
        if(s.bookingId!=null && !(s.advice != null && "PET".equals(request.action())) && !request.action().startsWith("PROFILE_") && s.profileUpdate == null && (!message || confirms(request.message())) && !emergency && !vetRequest) return finish(session,request,"Lịch đã được tạo. Bạn có thể xem chi tiết hoặc mở cuộc trò chuyện mới để đặt lịch khác.",List.of(),List.of(),bookings.get(user,s.bookingId),List.of());
        List<String> tools=new ArrayList<>();
        UUID previousInquiry = s.lastServiceInquiry;
        List<ServiceSearch.Match> retrieved = List.of();
        s.lastServiceInquiry = null;
        List<Pet> owned=getUserPets(user,tools);
        if (s.petId != null && owned.stream().noneMatch(p -> p.getId().equals(s.petId))) {
            s.petId = null;
            s.careConversationId = null;
            invalidate(s);
        }
        if (s.petId == null && owned.size() == 1 && session.revision() == 0) s.petId = owned.getFirst().getId();
        if ("START".equals(request.action()) && session.revision() == 0)
            return finish(session, request, WELCOME, List.of(), List.of(), null, tools);
        if(request.message()!=null && !request.message().isBlank()) s.messages.add(new Message("user",request.message().trim()));
        Choice referencedPlan = message && s.bookingId == null && s.recommendations != null
                ? referencedPlan(session,request.message()) : null;
        if ("PLAN".equals(request.action()) || referencedPlan != null) {
            var last = session.lastResponse() == null ? null : decode(session.lastResponse(), Response.class);
            var catalog = getServices(tools).stream().filter(RecommendationService::bookable).toList();
            if (referencedPlan == null) session.turn().select(s, last, catalog);
            else session.turn().select(s, last, catalog, new Request(session.id(), request.revision(),
                    request.requestId(), null, "PLAN", referencedPlan.id(), null, null, null,
                    referencedPlan.recommendationId(), referencedPlan.optionId()));
            // PLAN only supplies IDs. Recover the requested time from the locked server session.
            if (s.advice != null && s.advice.window() != null) {
                var when = s.advice.window();
                s.date = when.date();
                s.period = when.period();
                s.minute = when.minute();
                s.untilMinute = when.untilMinute();
                s.preferredStaffName = null;
            }
            s.advice = null;
            s.historyQuestion = null;
            invalidate(s);
            tools.add("select_recommendation");
            return suggest(session, request, user, owned, catalog, tools, "");
        }
        if (emergency || vetRequest) {
            s.advice = null;
            s.profile=null; s.profileUpdate=null; s.profileQuestion=null;
            s.careConversationId=null;
            s.historyQuestion=null;
            invalidate(s); s.serviceIds.clear(); s.period=null; s.date=null; s.minute=null; s.untilMinute=null; s.awaiting="TRIAGE";
            String reply = emergencyInquiry ? ClinicFaq.EMERGENCY_INFO : ClinicFaq.VET_REFERRAL;
            return finish(session,request,emergency ? ClinicFaq.EMERGENCY : reply,List.of(),List.of(),null,tools);
        }
        boolean profileAction = request.action().startsWith("PROFILE_");
        boolean updating = s.profileUpdate != null || s.profileQuestion != null;
        boolean updateAction = profileAction && (updating || Set.of("PROFILE_PICK", "PROFILE_CHANGE").contains(request.action()));
        boolean profileMessage = "MESSAGE".equals(request.action()) && !owned.isEmpty() && s.profile == null
                && !triage.looksLikeSymptoms(request.message()) && !CareIntentClassifier.asksForTreatment(request.message())
                && (ChatProfileUpdate.asks(request.message()) || ChatProfileUpdate.changes(request.message())
                    || updating && !profileAside(request.message()));
        if (updateAction || profileMessage) {
            s.advice = null;
            return existingProfile(session, request, user, owned, tools);
        }
        s.profileUpdate = null;
        s.profileQuestion = null;
        boolean profileReply = message && s.profile != null;
        if (profileAction || profileReply || (message && owned.isEmpty() && ChatPetProfile.requested(request.message()))) {
            if (profileAction || (!triage.looksLikeSymptoms(request.message()) && !CareIntentClassifier.asksForTreatment(request.message()))) {
                if (!profileReply || faq.answer(request.message(), getServices(tools)).isEmpty())
                    return profileTurn(session, request, user, owned, tools);
            }
        }
        if (message) {
            String social = socialReply(request.message());
            if (social != null) {
                s.lastServiceInquiry = previousInquiry;
                if (greeting(request.message()) && s.petId != null && s.draft == null && s.offers.isEmpty())
                    social = "Chào bạn! Hôm nay mình có thể giúp gì cho bé " + pet(s, owned).getName() + "?";
                return aside(session, request, social, List.of(), tools);
            }
        }
        if ("PET".equals(request.action()) && s.advice != null) {
            if (owned.stream().noneMatch(p -> p.getId().equals(request.choiceId())))
                throw new ResourceNotFoundException("Pet",request.choiceId());
            s.petId = request.choiceId();
            return recommend(session,request,user,owned,tools,s.advice);
        }
        if ("MESSAGE".equals(request.action()) && s.careConversationId == null
                && !triage.looksLikeSymptoms(request.message())
                && !CareIntentClassifier.asksForTreatment(request.message())) {
            String text = ServiceLanguage.normalize(request.message());
            var matches = owned.stream().filter(p -> names(request.message(),p.getName())).toList();
            if (s.bookingId == null && !owned.isEmpty() && request.choiceId() == null) {
                var response = bookingContext(session, request, user, owned, matches, previousInquiry, tools);
                if (response != null) return response;
            }
            var priorAdvice = s.advice;
            if (priorAdvice != null && priorAdvice.services() && !priorAdvice.products()) {
                String name = ServiceLanguage.petSwitch(text);
                if (name != null) {
                    var exact = owned.stream().filter(p -> fold(p.getName()).equals(name)).toList();
                    if (name.isEmpty() || !exact.isEmpty() || fold(text).matches("^(doi|chuyen)( sang| qua)? be .*")) {
                        boolean picking = s.petId == null;
                        s.petId = exact.size() == 1 ? exact.getFirst().getId() : null;
                        var requestForPet = picking ? priorAdvice : priorAdvice.forTurn(priorAdvice.window(), null);
                        return recommend(session, request, user, owned, tools, requestForPet);
                    }
                }
            }
            if (matches.size() == 1 && !matches.getFirst().getId().equals(s.petId) && s.petId != null)
                priorAdvice = null;
            if (priorAdvice != null && fold(text).matches("^(?:minh |toi )?(?:muon )?(?:bo|bot|go|thay|doi) .*")
                    && !CareIntentClassifier.asksRoutineAdvice(text)) {
                var change = ServiceLanguage.change(text, priorAdvice, getServices(tools).stream()
                        .filter(RecommendationService::bookable).toList());
                if (change != null) {
                    if (change.question() != null)
                        return finish(session,request,change.question(),List.of(),List.of(),null,tools);
                    return recommend(session,request,user,owned,tools,change.advice());
                }
            }
            if (!CareIntentClassifier.asksRoutineAdvice(text) && ServiceConstraints.applies(text)) {
                var available = getServices(tools).stream().filter(RecommendationService::bookable).toList();
                var restrictions = ServiceConstraints.read(text, priorAdvice, available);
                if (restrictions != null) {
                    if (restrictions.clarification() != null)
                        return finish(session, request, restrictions.clarification(), List.of(), List.of(), null, tools);
                    var scoped = ChatRecommendations.parse(restrictions.text(), priorAdvice, () -> available);
                    if (scoped != null) scoped = restrictions.apply(scoped);
                    if (scoped == null || scoped.needs().isEmpty())
                        return finish(session, request, "Bạn ghi rõ dịch vụ muốn làm nhé.", List.of(), List.of(), null, tools);
                    if (owned.isEmpty()) return profileTurn(session, request, user, owned, tools);
                    if (matches.size() == 1) s.petId = matches.getFirst().getId();
                    else if (matches.size() > 1) s.petId = null;
                    return recommend(session, request, user, owned, tools, scoped);
                }
            }
            boolean timed = PlanTiming.requested(text, priorAdvice, LocalDate.now(ZONE));
            boolean explicitPriority = ChatRecommendations.priority(text) != null
                    && !fold(text).matches(".*\\b(mua|san pham|lich su|so sanh|vi sao|giai thich|dat lich|sua tam|khan tam)\\b.*");
            if ((timed || explicitPriority) && !CareIntentClassifier.asksRoutineAdvice(text)) {
                var catalog = getServices(tools).stream().filter(RecommendationService::bookable).toList();
                String normalized = text;
                var mention = BookingChatSelection.mentions(text, catalog);
                if (mention.clarify()) {
                    normalized = ServiceConstraints.basicBath(text);
                    mention = BookingChatSelection.mentions(normalized, catalog);
                }
                if (!mention.clarify() && (!mention.services().isEmpty()
                        || priorAdvice != null && priorAdvice.services() && !priorAdvice.products())) {
                    String prefix = mention.services().isEmpty() ? "gợi ý lại " : "gợi ý ";
                    var query = ChatRecommendations.parse(prefix + normalized, priorAdvice, () -> catalog);
                    if (query != null && query.services() && !query.products() && !query.needs().isEmpty()) {
                        if (owned.isEmpty()) return profileTurn(session, request, user, owned, tools);
                        if (matches.size() == 1) s.petId = matches.getFirst().getId();
                        else if (matches.size() > 1) s.petId = null;
                        return recommend(session,request,user,owned,tools,query);
                    }
                }
            }
            if (!CareIntentClassifier.asksRoutineAdvice(text) && fold(text).matches(".*\\b(tam|mong|tai|long|chan|mat|care|coat|shedding|combo|cao)\\b.*")) {
                var choices = getServices(tools).stream().filter(RecommendationService::bookable).toList();
                String clarify = BookingChatSelection.clarification(text, choices);
                if (clarify != null) return finish(session, request, clarify, List.of(), List.of(), null, tools);
                var selection = BookingChatSelection.mentions(text, choices);
                if (selection.services().stream().anyMatch(v -> !v.getIncludedServiceIds().isEmpty())
                        && !ChatRecommendations.productIntent(text)
                        && !fold(text).matches(".*\\b(gia|bao nhieu|lich su|bo|doi|huy|tim gio|gio trong|may phut)\\b.*")) {
                    CatalogService.validateSelection(selection.services());
                    var named = String.join(", ", selection.services().stream().map(CareService::getName).toList());
                    return finish(session, request, "Bạn muốn đặt đúng " + named + "?",
                            selection.services().stream().map(v -> new Choice(v.getId(), v.getName(),
                                    v.getBasePrice().toPlainString() + " đ · " + v.getDurationMinutes() + " phút", "SERVICE")).toList(),
                            List.of(),null,tools);
                }
            }
            boolean priorityFollow = s.advice != null && s.advice.services() && ChatRecommendations.priority(text) != null
                    && !fold(text).matches(".*\\b(so sanh|giai thich|vi sao|dat lich|tim gio)\\b.*");
            boolean scopedFollow = priorAdvice != null && !Recommendation.Selection.DEFAULT.equals(priorAdvice.selection())
                    && (ChatRecommendations.budget(text) != null || fold(text).contains("goi y lai"));
            boolean interpret = agentEnabled && !scopedFollow && !priorityFollow && ChatRecommendations.needsReasoning(text);
            if (agentEnabled && !interpret && !priorityFollow) {
                var studio = ClinicFaq.studioInfo(text);
                if (studio.isPresent()) {
                    s.advice = null;
                    return finish(session, request, (String) studio.get().get("answer"), List.of(), List.of(), null,
                            tools, "STUDIO_INFO", links(studio.get()));
                }
                if (CareIntentClassifier.asksRoutineAdvice(text)) {
                    var result = care.respond(user, text, null, s.petId);
                    if ("care".equals(result.get("mode"))) {
                        s.advice = null;
                        tools.add("public_care");
                        return finish(session, request, (String) result.get("answer"), List.of(), List.of(), null,
                                tools, "CARE", links(result));
                    }
                }
                var detail = ClinicFaq.serviceDetail(text, previousInquiry, () -> getServices(tools));
                if (detail.isPresent()) {
                    s.lastServiceInquiry = detail.get().service().getId();
                    s.advice = null;
                    return finish(session, request, detail.get().answer(), List.of(), List.of(), null, tools, "SERVICE_INFO",
                            List.of(new Source(ClinicFaq.CATALOG.get("header"), ClinicFaq.CATALOG.get("sourceUrl"))));
                }
            }
            if ("ADVICE_SPECIES".equals(s.awaiting) && s.advice != null && s.advice.products() && s.petId != null) {
                var species = ChatPetProfile.speciesReply(text);
                if (species != null) return recommend(session, request, user, owned, tools, s.advice, species);
            }
            var query = interpret ? null : ChatRecommendations.parse(text, priorAdvice, () -> getServices(tools));
            // Explicit service IDs, exclusions and an ongoing plan take precedence over similarity.
            if (priorAdvice == null && s.serviceIds.isEmpty() && s.draft == null && s.offers.isEmpty()
                    && (query == null || !query.products() && query.needs().isEmpty())
                    && ServiceSearch.relevant(text) && !ChatRecommendations.productIntent(text)) {
                retrieved = serviceSearch.search(request.message());
                if (!retrieved.isEmpty()) {
                    tools.add("search_services_semantic");
                    String q = fold(text);
                    boolean simple = !q.matches("(?s).*\\b(khong|dung|tru|bo|va|kem|dat lich|tim gio|hoac|chi|thay|doi|so sanh)\\b.*")
                            && BookingChatSelection.mentions(text, getServices(tools)).services().isEmpty();
                    if (simple && ServiceSearch.confident(retrieved)) {
                        var top = retrieved.getFirst();
                        if (q.matches("(?s).*\\b(goi y|de xuat|ngan sach|toi da)\\b.*") || ChatRecommendations.statedBudget(text) != null) {
                            if (query == null) query = ChatRecommendations.parse("gợi ý dịch vụ " + text, null, () -> getServices(tools));
                            if (query != null && !query.products() && query.needs().isEmpty())
                                query = new Advice(true, false, top.needs(), Set.of(), query.budget(), query.minutes(), Map.of(),
                                        query.selection(), query.window(), query.priority());
                        } else if (q.matches("(?s).*\\b(dich vu|shop co|tu van|lam dep|mem muot|kho xo)\\b.*")) {
                            s.lastServiceInquiry = top.id();
                            return finish(session, request, "Bạn có thể tham khảo " + top.answer(), List.of(), List.of(),
                                    null, tools, "SERVICE_INFO", List.of(new Source(ClinicFaq.CATALOG.get("header"),
                                            ClinicFaq.CATALOG.get("sourceUrl"))));
                        }
                    }
                    if (agentEnabled && query != null && query.needs().isEmpty()) query = null;
                }
            }
            if (query == null && s.advice != null && matches.size() == 1
                    && fold(text).matches("^(?:chon |cho )?(?:be )?" + java.util.regex.Pattern.quote(fold(matches.getFirst().getName())) + "[.!]?$"))
                query = s.advice;
            if (query != null) {
                if (owned.isEmpty()) return profileTurn(session, request, user, owned, tools);
                if (matches.size() == 1) s.petId = matches.getFirst().getId();
                else if (matches.size() > 1) s.petId = null;
                return recommend(session,request,user,owned,tools,query);
            }
        }
        var previousAdvice = s.advice;
        s.advice = null;
        boolean conversational = message && s.careConversationId == null
                && !triage.looksLikeSymptoms(request.message()) && !CareIntentClassifier.asksForTreatment(request.message());
        boolean useAgent = conversational && agentEnabled && (!owned.isEmpty() || ChatRecommendations.needsReasoning(request.message()))
                && !(confirms(request.message()) && (s.draft != null || "TRIAGE".equals(s.awaiting)))
                && !fold(request.message()).matches(".*\\b(khong dat nua|huy ban nhap|dung dat lich)\\b.*");
        String question = s.historyQuestion;
        if (conversational && CareHistoryChat.asked(request.message()) && ChatRecommendations.priority(request.message()) == null
                && !(useAgent && fold(request.message()).matches(".*\\b(dat|book|hen|tim gio|goi y|so sanh)\\b.*"))) {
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
        if (question != null && conversational) {
            String reply = fold(request.message()).replaceFirst("^(?:chon |cho )?(?:be )?", "").replaceFirst("( nhe| a)?[.!?]*$", "");
            var chosen = owned.stream().filter(p -> reply.equals(fold(p.getName()))).toList();
            if (!chosen.isEmpty()) return historyReply(session, request, user, owned, question,
                    chosen.size() == 1 ? chosen.getFirst() : null, tools);
            if (reply.matches("[1-9][0-9]?")) {
                int index = Integer.parseInt(reply) - 1;
                return historyReply(session, request, user, owned, question, index < owned.size() ? owned.get(index) : null, tools);
            }
        }
        if (useAgent) {
            String q = fold(request.message()).replaceAll("[.!?,]+$", "");
            if (q.matches("(?:(?:shop|ben minh|petcare|studio) )?(?:co (?:nhung )?dich vu (?:gi|nao)|(?:xem )?danh sach dich vu|(?:cho minh |cho toi )?(?:xem )?bang gia(?: dich vu)?)(?: a| vay| nhe)?")) {
                var catalog = getServices(tools).stream().filter(v -> !v.isRequiresVeterinarian()).toList();
                if (!catalog.isEmpty()) {
                    var quote = ClinicFaq.priceQuote("Bảng giá", catalog).orElseThrow();
                    var choices = catalog.stream().limit(10).map(item -> new Choice(item.getId(),
                            "Đặt lịch " + item.getName(), "", "MESSAGE")).toList();
                    return finish(session, request, quote.answer(), choices, List.of(), null, tools, "PRICE",
                            List.of(new Source(ClinicFaq.CATALOG.get("header"), ClinicFaq.CATALOG.get("sourceUrl"))));
                }
            }
            if (s.bookingId == null && s.draft == null && s.serviceIds.isEmpty()
                    && q.matches("(minh muon |toi muon |cho minh )?(dat lich|dat hen|book lich)( cho toi| cho minh| nhe| a)?"))
                return suggest(session, request, user, owned, getServices(tools), tools, "");
            var slots = simpleSlots(session, request, owned, tools);
            if (slots != null) return slots;
            boolean slotNumber = "SLOT".equals(s.awaiting) && !s.offers.isEmpty() && session.lastResponse() != null
                    && fold(request.message()).matches("(chon |lay |khung |gio )?[1-9][0-9]?")
                    && !decode(session.lastResponse(), Response.class).slots().isEmpty();
            if (!slotNumber && !(request.choiceId() != null && session.lastResponse() != null
                    && "PRICE".equals(decode(session.lastResponse(), Response.class).stage())))
                return agentTurn(session, request, user, owned, tools, previousAdvice, retrieved);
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
            if (owned.isEmpty() && fold(request.message()).matches(".*\\b(co (nhung )?dich vu (gi|nao)|danh sach dich vu|cac dich vu hien co)\\b.*")
                    && !catalog.isEmpty()) {
                var options = catalog.stream().map(item -> new Choice(item.getId(),
                        "Đặt lịch " + item.getName(), "", "MESSAGE")).toList();
                return finish(session, request, "Bạn có thể hỏi giá hoặc chọn dịch vụ để bắt đầu đặt lịch.",
                        options, List.of(), null, tools, "SERVICES");
            }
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
        if (owned.isEmpty()) {
            s.petId = null;
            s.draft = null;
            if (greeting) return finish(session, request, "Bạn có thể hỏi giá dịch vụ hoặc tạo hồ sơ bé ngay tại đây.",
                    List.of(profileChoice("PROFILE_BEGIN", "Tạo hồ sơ thú cưng")), List.of(), null, tools, "NO_PET");
            if (agentEnabled && "MESSAGE".equals(request.action())
                    && !fold(request.message()).matches(".*\\b(dat lich|dat hen|dat cho|book|hen gio|chon gio)\\b.*"))
                return agentTurn(session, request, user, owned, tools, previousAdvice, retrieved);
            return profileTurn(session, request, user, owned, tools);
        }
        if(catalog.isEmpty()) return finish(session,request,"Cơ sở chưa có dịch vụ khả dụng. Bạn liên hệ cơ sở để được hỗ trợ nhé.",List.of(),List.of(),null,tools);
        if(owned.stream().noneMatch(p->p.getId().equals(s.petId))) { s.petId=null; s.draft=null; }
        if(s.serviceIds.removeIf(id -> catalog.stream().noneMatch(v -> v.getId().equals(id)))) {
            invalidate(s);
            return serviceMenu(session,request,catalog,tools,"Một dịch vụ vừa ngừng nhận lịch. Bạn kiểm tra lại lựa chọn nhé. ");
        }
        if(greeting) {
            if(s.draft!=null) return finish(session,request,"Bạn có thể kiểm tra bản nháp hoặc chỉnh dịch vụ bên dưới.",List.of(),List.of(),null,tools);
            return suggest(session,request,user,owned,catalog,tools,"");
        }
        boolean confirm="CONFIRM".equals(request.action()) || ("MESSAGE".equals(request.action()) && confirms(request.message()));
        if (confirm && s.draft != null && session.lastResponse() != null
                && decode(session.lastResponse(), Response.class).draft() == null) return draftResponse(session, request, tools);
        if(confirm && "TRIAGE".equals(s.awaiting))
            return finish(session,request,"Lượt đặt lịch đã dừng. Hãy ưu tiên đưa bé đến cơ sở thú y đang tiếp nhận.",List.of(),List.of(),null,tools);
        if(confirm) return confirm(session,request,user,owned,catalog,tools);
        if("MESSAGE".equals(request.action()) && fold(request.message()).matches("(huy|huy ban nhap|khong dat nua|thoi|dung dat lich)")) {
            resetBooking(s);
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
                // A package toggle can replace covered singles. Make that transition explicit.
                var replaced = BookingChatSelection.selected(s.serviceIds, catalog).stream()
                        .filter(v -> item.coveredServiceIds().contains(v.getId())).toList();
                if (!replaced.isEmpty()) {
                    s.serviceIds.removeAll(item.coveredServiceIds());
                    BookingChatSelection.add(s.serviceIds,item,catalog);
                    return serviceMenu(session,request,catalog,tools,"Đã chuyển sang " + item.getName()
                            + " để tránh trùng công việc với " + String.join(", ", replaced.stream().map(CareService::getName).toList()) + ". ");
                }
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
        return suggest(session,request,user,owned,catalog,tools,"");
    }
    private static Choice profileChoice(String action, String label) {
        return new Choice(UUID.randomUUID(), label, "", action);
    }

    private static boolean profileAside(String text) {
        return fold(text).matches(".*\\b(dat lich|dich vu|bang gia|lich su|xem ghi nhan|dat lai)\\b.*");
    }

    private Response existingProfile(Session session, Request request, UUID user, List<Pet> owned, List<String> tools) {
        State s = session.state();
        String action = request.action();
        String text = Objects.toString(request.message(), "");
        var pending = s.profileUpdate;
        if (!SecurityUtils.hasPermission("pet:read") || ("PROFILE_SAVE".equals(action) && !SecurityUtils.hasPermission("pet:write")))
            throw new AccessDeniedException("Bạn không có quyền thực hiện thao tác này.");
        if (pending != null && "MESSAGE".equals(action)) {
            String input = text;
            boolean switching = owned.stream().anyMatch(p -> !p.getId().equals(s.petId) && names(input, p.getName()));
            if (switching || (ChatProfileUpdate.asks(text) && !ChatProfileUpdate.changes(text))) {
                s.profileUpdate = null;
                pending = null;
            }
        }
        var cancel = profileChoice("PROFILE_CANCEL", "Hủy cập nhật");
        if ("PROFILE_CANCEL".equals(action) || fold(text).matches("huy|huy cap nhat|thoi|khong sua nua")) {
            s.profileUpdate = null;
            s.profileQuestion = null;
            return finish(session, request, "Đã hủy cập nhật. Hồ sơ của bé vẫn giữ nguyên.",
                    List.of(), List.of(), null, tools, "PROFILE_CANCELLED");
        }

        Pet target;
        if (Set.of("PROFILE_PICK", "PROFILE_CHANGE").contains(action)) {
            if (session.lastResponse() == null || decode(session.lastResponse(), Response.class).choices().stream()
                    .noneMatch(c -> action.equals(c.action()) && c.id().equals(request.choiceId())))
                throw new BusinessException("Hãy chọn bé từ danh sách hiện tại.");
            target = owned.stream().filter(p -> p.getId().equals(request.choiceId())).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Pet", request.choiceId()));
            if ("PROFILE_PICK".equals(action)) text = s.profileQuestion;
        } else if (pending != null) {
            UUID pendingPetId = pending.petId();
            target = owned.stream().filter(p -> p.getId().equals(pendingPetId)).findFirst().orElse(null);
            if (target == null || target.getVersion() != pending.version()) return staleProfile(session, request, tools);
        } else {
            if (!"MESSAGE".equals(action)) throw new BusinessException("Không có bản nháp cập nhật.");
            String input = text;
            var named = owned.stream().filter(p -> names(input, p.getName())).toList();
            target = named.size() == 1 ? named.getFirst() : null;
            if (named.isEmpty() && request.choiceId() != null) {
                target = owned.stream().filter(p -> p.getId().equals(request.choiceId())).findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Pet", request.choiceId()));
            } else if (named.isEmpty() && owned.size() == 1) target = owned.getFirst();
            if (target == null) {
                if (s.profileQuestion == null || ChatProfileUpdate.changes(text) || ChatProfileUpdate.asks(text))
                    s.profileQuestion = text;
                var choices = new ArrayList<Choice>();
                for (Pet pet : owned) choices.add(new Choice(pet.getId(), pet.getName(),
                        ChatPetProfile.speciesLabel(pet.getSpecies()) + " · " + ChatProfileUpdate.weight(pet.getWeight()), "PROFILE_PICK"));
                choices.add(cancel);
                return finish(session, request, "Bạn muốn xem hoặc sửa hồ sơ của bé nào?", choices, List.of(), null, tools, "PROFILE_PICK");
            }
            if (s.profileQuestion != null && !ChatProfileUpdate.changes(text) && !ChatProfileUpdate.asks(text)) text = s.profileQuestion;
        }
        s.profileQuestion = null;
        if (!Objects.equals(s.petId, target.getId())) {
            s.petId = target.getId();
            s.careConversationId = null;
            s.recommendations = null;
            invalidate(s);
        }
        if ("PROFILE_SAVE".equals(action)) {
            if (pending == null || pending.confirmation() == null || !pending.confirmation().equals(request.choiceId())
                    || !"PROFILE_UPDATE_REVIEW".equals(decode(session.lastResponse(), Response.class).stage()))
                throw new BusinessException("Hãy kiểm tra lại thay đổi trước khi xác nhận.");
            // Recheck the version under a row lock, even if the persistence context already holds the pet.
            var versions = jdbc.query("SELECT version FROM pets WHERE id=? AND owner_id=? AND is_active FOR UPDATE",
                    (rs, i) -> rs.getLong(1), target.getId(), user);
            if (!versions.equals(List.of(pending.version()))) return staleProfile(session, request, tools);
            petService.update(user, target.getId(), ChatProfileUpdate.request(target, pending));
            tools.add("update_pet");
            s.profileUpdate = null;
            s.recommendations = null;
            return finish(session, request, "Đã cập nhật hồ sơ.\n" + ChatProfileUpdate.summary(target),
                    List.of(), List.of(), null, tools, "PROFILE_SAVED");
        }

        if (pending != null && pending.confirmation() != null && "MESSAGE".equals(action) && confirms(text)) {
            var last = decode(session.lastResponse(), Response.class);
            return finish(session, request, ChatProfileUpdate.review(target, pending) + "\nBấm “Xác nhận cập nhật” để lưu.",
                    last.choices(), List.of(), null, tools, "PROFILE_UPDATE_REVIEW");
        }
        if (!Set.of("MESSAGE", "PROFILE_EDIT", "PROFILE_PICK", "PROFILE_CHANGE").contains(action))
            throw new BusinessException("Lựa chọn cập nhật không hợp lệ.");
        if (pending == null && !"PROFILE_CHANGE".equals(action) && !ChatProfileUpdate.changes(text)) {
            return finish(session, request, ChatProfileUpdate.summary(target),
                    List.of(new Choice(target.getId(), "Cập nhật hồ sơ", "", "PROFILE_CHANGE")), List.of(), null, tools, "PROFILE_VIEW");
        }
        if (pending == null) pending = ChatProfileUpdate.start(target);
        s.profileUpdate = new ProfileUpdate(pending.petId(), pending.version(), pending.weight(), pending.allergies(), null);
        String prompt = ChatProfileUpdate.HELP;
        if (!"PROFILE_CHANGE".equals(action) && !"PROFILE_EDIT".equals(action)) {
            try {
                var revised = ChatProfileUpdate.revise(pending, text);
                String review = ChatProfileUpdate.review(target, revised);
                if (review != null) {
                    s.profileUpdate = revised;
                    return finish(session, request, review,
                            List.of(new Choice(revised.confirmation(), "Xác nhận cập nhật", "", "PROFILE_SAVE"),
                                    profileChoice("PROFILE_EDIT", "Chỉnh sửa"), cancel), List.of(), null, tools, "PROFILE_UPDATE_REVIEW");
                }
                prompt = "Thông tin này đã có trong hồ sơ. " + ChatProfileUpdate.HELP;
            } catch (IllegalArgumentException invalid) {
                prompt = invalid.getMessage();
            }
        }
        return finish(session, request, ChatProfileUpdate.summary(target) + "\n" + prompt,
                List.of(cancel), List.of(), null, tools, "PROFILE_UPDATE_EDIT");
    }

    private Response staleProfile(Session session, Request request, List<String> tools) {
        session.state().profileUpdate = null;
        return finish(session, request, "Hồ sơ vừa thay đổi ở nơi khác. Mình đã bỏ bản nháp để tránh ghi đè. Bạn xem lại hồ sơ rồi cập nhật nhé.",
                List.of(), List.of(), null, tools, "PROFILE_STALE");
    }

    private Response profileTurn(Session session, Request request, UUID user, List<Pet> owned, List<String> tools) {
        State state = session.state();
        String action = request.action();
        Profile p = state.profile;
        boolean initial = p == null;
        if (initial && !Set.of("PROFILE_BEGIN", "MESSAGE", "FROM_CARE").contains(action))
            throw new BusinessException("Không có bản nháp hồ sơ để xác nhận.");
        if ("PROFILE_CANCEL".equals(action) || fold(request.message()).matches("huy|huy ho so|thoi|khong tao nua")) {
            state.profile = null;
            return finish(session, request, "Đã bỏ bản nháp hồ sơ. Bạn vẫn có thể hỏi giá dịch vụ.",
                    List.of(), List.of(), null, tools, "PROFILE_CANCELLED");
        }
        if ("PROFILE_SAVE".equals(action)) {
            if (p.confirmation == null || !p.confirmation.equals(request.choiceId())
                    || !"PROFILE_REVIEW".equals(decode(session.lastResponse(), Response.class).stage()))
                throw new BusinessException("Hãy kiểm tra lại bản nháp trước khi lưu.");
            // Serialize first-profile confirmations across simultaneous chat sessions.
            jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", UUID.class, user);
            owned = getUserPets(user, tools);
        }
        if (!owned.isEmpty()) {
            state.profile = null;
            return finish(session, request, "Bạn đã có hồ sơ. Chọn bé để tiếp tục, mình chưa tạo thêm hồ sơ nào.",
                    owned.stream().map(pet -> new Choice(pet.getId(),pet.getName(),pet.getSpecies(),"PET")).toList(),
                    List.of(), null, tools, "PET");
        }
        if (initial) {
            p = new Profile();
            state.profile = p;
            if (!"PROFILE_BEGIN".equals(action) && !ChatPetProfile.requested(request.message()))
                p.resume = request.message();
        }
        var cancel = profileChoice("PROFILE_CANCEL", "Hủy tạo hồ sơ");
        if ("PROFILE_SAVE".equals(action)) {
            UUID breedId = p.breed == null ? null : jdbc.query(
                    "SELECT id FROM breeds WHERE lower(name)=lower(?) AND upper(species)=? ORDER BY id LIMIT 1",
                    (rs,i) -> rs.getObject(1, UUID.class), p.breed, p.species).stream().findFirst().orElse(null);
            var saved = petService.create(user, ChatPetProfile.request(p, breedId));
            state.petId = saved.id();
            state.profile = null;
            tools.add("create_pet");
            var next = p.resume == null ? List.<Choice>of()
                    : List.of(new Choice(UUID.randomUUID(), p.resume, "Tiếp tục yêu cầu ban đầu", "MESSAGE"));
            return finish(session, request, "Đã tạo hồ sơ " + saved.name() + ".",
                    next, List.of(), null, tools, "PROFILE_SAVED");
        }
        p.confirmation = null;
        if ("PROFILE_EDIT".equals(action))
            return finish(session, request, "Gửi thông tin cần sửa, ví dụ “Tên Bông, mèo, 4 kg” hoặc “Không dị ứng”.",
                    List.of(cancel), List.of(), null, tools, "PROFILE_EDIT");
        String error = null;
        if ("PROFILE_SKIP".equals(action)) p.askedAllergies = true;
        else if (!"PROFILE_BEGIN".equals(action)) error = ChatPetProfile.collect(p, request.message(), initial);
        String prompt = error != null ? error : ChatPetProfile.prompt(p);
        if (prompt != null) {
            var choices = new ArrayList<Choice>();
            if (p.name != null && p.species != null && error == null)
                choices.add(profileChoice("PROFILE_SKIP", "Bỏ qua thông tin dị ứng"));
            choices.add(cancel);
            return finish(session, request, (initial ? "Mình có thể tạo hồ sơ bé ngay tại đây. " : "") + prompt,
                    choices, List.of(), null, tools, "PROFILE_DETAILS");
        }
        p.confirmation = UUID.randomUUID();
        return finish(session, request, ChatPetProfile.review(p),
                List.of(new Choice(p.confirmation, "Xác nhận tạo hồ sơ", "", "PROFILE_SAVE"),
                        profileChoice("PROFILE_EDIT", "Chỉnh sửa"), cancel), List.of(), null, tools, "PROFILE_REVIEW");
    }

    private Response recommend(Session session, Request request, UUID user, List<Pet> owned,
                               List<String> tools, Advice query) {
        return recommend(session, request, user, owned, tools, query, null);
    }

    private Response recommend(Session session, Request request, UUID user, List<Pet> owned,
                               List<String> tools, Advice query, String confirmedSpecies) {
        State s = session.state();
        invalidate(s);
        s.historyQuestion = null;
        s.awaiting = "ADVICE";
        if (query.services() && !query.products() && "MESSAGE".equals(request.action()) && query != s.advice) {
            String text = ServiceLanguage.normalize(request.message());
            var today = LocalDate.now(ZONE);
            var details = PlanTiming.parseTime(text, today);
            var window = query.window();
            if (details.dateMentioned() || PlanTiming.requested(text, s.advice, today)) {
                if (details.error() != null) {
                    s.advice = query.forTurn(null, null);
                    s.recommendations = null;
                    return finish(session, request, details.error(), List.of(), List.of(), null, tools);
                }
                window = PlanTiming.window(details, window);
                if (window == null) window = new PlanWindow(null, "ANY", null, null);
            }
            query = query.forTurn(window, ChatRecommendations.priority(text));
        }
        advice.rememberPreferences(s, request.message());
        var reply = advice.suggest(session.turn(), CHAT_RULE, owned, s, query, tools, confirmedSpecies);
        ChatRecommendations.rememberAdvice(s, query, reply.choices());
        var window = query.window();
        if (window != null && !query.products() && s.recommendations != null && !reply.choices().isEmpty()) {
            if (window.date() == null || window.date().isBefore(LocalDate.now(ZONE)))
                return finish(session, request, reply.text() + " Bạn muốn kiểm tra giờ trống ngày nào?",
                        reply.choices(), List.of(), null, tools, "ADVICE");
            var choices = previewSlots(s, window, reply.choices(), tools);
            boolean any = choices.stream().anyMatch(c -> c.availability().earliest() != null);
            String note = any ? "Giờ trống cho ngày " + window.date().format(DATE)
                    + " được kiểm tra theo từng phương án. Chọn phương án để xem lại giờ trước khi đặt."
                    : "Các phương án chưa có giờ phù hợp ngày " + window.date().format(DATE)
                    + ". Bạn có thể nhắn một buổi hoặc ngày khác.";
            return finish(session, request, reply.text() + "\n" + note, choices, List.of(), null, tools, "ADVICE");
        }
        return finish(session, request, reply.text(), reply.choices(), List.of(), null, tools, "ADVICE");
    }

    private List<Choice> previewSlots(State state, PlanWindow window, List<Choice> cards, List<String> tools) {
        tools.add("find_available_slots");
        var plans = cards.stream().map(card -> state.recommendations.recommendations().stream()
                .filter(o -> o.optionId().equals(card.optionId())).findFirst().orElseThrow(ChatPlan::changed)
                .serviceIds()).toList();
        var results = schedules.availableForPlans(window.date(), plans, state.petId);
        return java.util.stream.IntStream.range(0, cards.size()).mapToObj(i -> {
            var card = cards.get(i);
            var options = orderedSlots(results.get(i)).stream()
                    .filter(o -> inPeriod(window.period(), window.minute(), window.untilMinute(),
                            o.startTime().toLocalTime())).toList();
            if (options.isEmpty()) return card.withAvailability(new Availability(window.date(), null, null, 0));
            var first = options.getFirst();
            int count = (int) options.stream().map(Slot::staffId).distinct().count();
            return card.withAvailability(new Availability(window.date(), first.startTime(), first.staffName(), count));
        }).toList();
    }

    private Response simpleSlots(Session session, Request request, List<Pet> owned, List<String> tools) {
        var s = session.state();
        if (s.bookingId != null || s.draft != null || s.petId == null || s.budget != null
                || s.preferredStaffName != null || s.maxDurationMinutes != null) return null;
        boolean hasSelection = ("SLOT".equals(s.awaiting) || "DATE".equals(s.awaiting)) && !s.serviceIds.isEmpty();
        var time = slotInquiry(request.message(), pet(s, owned).getName(), hasSelection, LocalDate.now(ZONE));
        if (time == null) return null;
        var catalog = getServices(tools).stream().filter(v -> !v.isRequiresVeterinarian()).toList();
        if (time.service() != null) {
            String service = time.service();
            var match = BookingChatSelection.mentions(service, catalog);
            if (match.clarify() || match.services().size() != 1) return null;
            var item = match.services().getFirst();
            if (!service.equals(fold(item.getName())) && !service.matches("tam|cat tia|cao long|ve sinh tai|chai long|go roi")) return null;
            if (catalog.stream().filter(v -> fold(v.getName()).equals(fold(item.getName()))).count() != 1) return null;
            if (item.getDurationMinutes() > 210) return null;
            s.serviceIds.clear();
            s.serviceIds.add(item.getId());
        }
        var selected = BookingChatSelection.selected(s.serviceIds, catalog);
        if (selected.size() != s.serviceIds.size() || selected.stream().mapToInt(CareService::getDurationMinutes).sum() > 210)
            return null;
        s.historyQuestion = null;
        s.recommendations = null;
        s.date = time.date(); s.period = time.period(); s.minute = null; s.untilMinute = null;
        s.offers = agentSlots(s, tools);
        s.awaiting = "SLOT";
        return slotReply(session, request, owned, tools);
    }

    private Response slotReply(Session session, Request request, List<Pet> owned, List<String> tools) {
        var s = session.state();
        String day = s.date.format(DATE);
        String answer = s.offers.isEmpty()
                ? "Mình chưa thấy giờ phù hợp cho bé " + pet(s, owned).getName() + " ngày " + day + ". Bạn muốn xem buổi khác hay đổi ngày?"
                : "Ngày " + day + ", bé " + pet(s, owned).getName() + " có thể đến từ "
                    + s.offers.getFirst().startTime().format(DateTimeFormatter.ofPattern("HH:mm"))
                    + ". Bạn chọn giờ và nhân viên phù hợp bên dưới nhé.";
        return finish(session, request, answer, List.of(), s.offers, null, tools, "SLOT");
    }

    private Response agentTurn(Session session, Request request, UUID user, List<Pet> owned, List<String> tools,
                               Advice previousAdvice, List<ServiceSearch.Match> retrieved) {
        State s = session.state();
        // Successful free-text turns invalidate the old draft; failures roll back with the session transaction.
        s.draft = null;
        if ("CONFIRM".equals(s.awaiting)) s.awaiting = "SLOT";
        var catalog = services.findAll().stream().filter(CareService::isActive)
                .filter(v -> !v.isRequiresVeterinarian() && !ClinicFaq.isClinicalService(v.getName())).toList();
        var refs = new LinkedHashMap<String, UUID>();
        owned.stream().sorted(Comparator.comparing(Pet::getId)).forEach(p -> refs.put("p" + (refs.size() + 1), p.getId()));
        for (var service : catalog.stream().sorted(Comparator.comparing(CareService::getId)).toList())
            refs.put("s" + (refs.size() + 1), service.getId());
        var messages = new ArrayList<Map<String, Object>>();
        s.historyQuestion = null;
        s.messages.stream().skip(Math.max(0, s.messages.size() - 7))
                .filter(m -> !"care_history".equals(m.kind())).forEach(m ->
                messages.add(Map.of("role", m.role(), "content", m.text())));
        var sources = new ArrayList<Source>();
        String groundedCareAnswer = null;
        var listings = new ArrayList<ChatRecommendations.Listing>();
        ChatRecommendations.Reply shopping = null;
        Recommendation.Response shoppingServices = null;
        UUID shoppingPet = null;
        var mentioned = owned.stream().filter(p -> names(request.message(), p.getName())).toList();
        var previous = mentioned.stream().allMatch(p -> p.getId().equals(s.petId)) ? previousAdvice : null;
        var stated = ChatRecommendations.shoppingRequest(request.message(), catalog, previous);
        boolean productIntent = stated != null || ChatRecommendations.productIntent(request.message());
        Long statedBudget = ChatRecommendations.statedBudget(request.message());
        String question = fold(request.message());
        boolean slotSearch = question.matches(".*\\b(tim gio|xem gio|gio trong|con lich|tim lich|xem lich trong)\\b.*")
                && !question.matches(".*\\b(goi y|tu van|ngan sach|so sanh|mua|gia|san pham|phuong an|dich vu khac|combo)\\b.*")
                && stated == null && statedBudget == null && ChatRecommendations.productTerms(question).isEmpty();
        var promptCatalog = catalog;
        if (slotSearch && !question.matches(".*\\b(lan truoc|gan nhat|lich su|nhu cu|lan cuoi|nhu lan|giong lan|hoac|thay vi)\\b.*")) {
            var match = BookingChatSelection.mentions(request.message(), catalog);
            if (!match.clarify() && !match.services().isEmpty()) {
                var ids = new HashSet<>(s.serviceIds);
                for (var item : match.services()) {
                    ids.add(item.getId());
                    ids.addAll(item.getIncludedServiceIds());
                }
                promptCatalog = catalog.stream().filter(item -> ids.contains(item.getId())
                        || match.services().stream().anyMatch(m -> fold(m.getName()).equals(fold(item.getName())))).toList();
            }
        }
        if (mentioned.size() == 1 && !mentioned.getFirst().getId().equals(s.petId)) {
            s.petId = mentioned.getFirst().getId();
            s.recommendations = null;
            s.serviceIds.clear();
            s.budget = null;
            s.maxDurationMinutes = null;
            invalidate(s);
        }
        if (mentioned.size() <= 1) advice.rememberPreferences(s, request.message());
        var callIds = new HashSet<String>();
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(45).toNanos();
        int callsMade = 0;
        for (int round = 0; round < 7; round++) {
            tools.add("agent_step");
            for (var slot : s.offers) if (!refs.containsValue(slot.id())) refs.put("t" + (refs.size() + 1), slot.id());
            var context = agentContext(s);
            if (!retrieved.isEmpty()) context.put("serviceMatches", retrieved);
            if (slotSearch) context.put("slotSearch", true);
            if (statedBudget != null && statedBudget > 0) context.put("customerBudgetVnd", statedBudget);
            if (stated != null && stated.services()) context.put("requestedPlan", stated);
            context.put("pets", owned.stream().map(ChatProfileUpdate::context).toList());
            context.put("catalogColumns", List.of("id", "name", "price", "durationMinutes", "components"));
            context.put("catalog", promptCatalog.stream().map(v -> List.of(v.getId(), v.getName(), v.getBasePrice(),
                    v.getDurationMinutes(), v.getIncludedServiceIds())).toList());
            JsonNode assistant;
            try {
                assistant = agent.step(messages, json.convertValue(agentReferences(json.valueToTree(context), refs),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}), deadline);
            } catch (org.springframework.web.server.ResponseStatusException unavailable) {
                if (round == 0 && unavailable.getStatusCode().value() == 503) {
                    // Reload the locked session before saving a reply. No speculative edits or new draft.
                    var original = lock(user, session.id(), request);
                    if (original.revision() == 0 && owned.size() == 1) original.state().petId = owned.getFirst().getId();
                    original.state().messages.add(new Message("user", request.message().trim()));
                    tools.add("agent_unavailable");
                    return finish(original, request, "Trợ lý PetCare đang bận. Mình vẫn tra được giá, giờ mở cửa và lịch trống. "
                            + "Bạn thử nhắn “Tìm giờ tắm sáng mai” hoặc mở mục Đặt lịch nhé.",
                            List.of(), List.of(), null, tools, "AGENT_BUSY");
                }
                if (shopping == null && !tools.contains("search_products") && !tools.contains("recommend_services")
                        && !tools.contains("find_available_slots")) throw unavailable;
                break; // Still show validated offers when the explanation provider times out.
            }
            if (assistant == null || !"assistant".equals(assistant.path("role").asText())) throw AgentClient.unavailable();
            JsonNode calls = assistant.path("tool_calls");
            if (calls.isMissingNode() || calls.isNull() || (calls.isArray() && calls.isEmpty())) {
                String answer = assistant.path("content").asText("").trim();
                if (answer.isBlank() || answer.length() > 6000) throw AgentClient.unavailable();
                if (groundedCareAnswer != null && shopping == null && !tools.contains("find_available_slots") && !tools.contains("recommend_services")) answer = groundedCareAnswer;
                answer = guardAgentReply(answer.replace("**", ""), s.bookingId != null);
                for (var entry : refs.entrySet()) {
                    String label = owned.stream().filter(p -> p.getId().equals(entry.getValue())).map(Pet::getName).findFirst()
                            .orElseGet(() -> catalog.stream().filter(v -> v.getId().equals(entry.getValue())).map(CareService::getName).findFirst().orElse("giờ trong danh sách"));
                    answer = answer.replaceAll("\\(\\s*" + java.util.regex.Pattern.quote(entry.getKey()) + "\\s*\\)", "")
                            .replaceAll("\\b" + java.util.regex.Pattern.quote(entry.getKey()) + "\\b", java.util.regex.Matcher.quoteReplacement(label));
                }
                var currentSlots = tools.contains("find_available_slots") ? s.offers : List.<Slot>of();
                if (shopping != null && shoppingPet.equals(s.petId)) {
                    s.recommendations = shoppingServices;
                    if (!ChatRecommendations.supportedPrices(answer, listings, shopping.choices(), s.advice.budget()))
                        answer = shopping.text();
                    s.awaiting = currentSlots.isEmpty() ? "ADVICE" : "SLOT";
                    return finish(session, request, answer, shopping.choices(), currentSlots, null, tools, s.awaiting, sources);
                }
                s.awaiting = currentSlots.isEmpty() ? "AGENT" : "SLOT";
                var choices = session.turn().serviceChoices(s.recommendations);
                if (tools.contains("search_products") && (listings.isEmpty() || CareIntentClassifier.containsDose(assistant.path("content").asText())
                        || !ChatRecommendations.supportedPrices(answer, listings, choices, ChatRecommendations.budget(request.message()))))
                    answer = ChatRecommendations.listingText(listings);
                else if (s.recommendations != null && tools.contains("recommend_services") && currentSlots.isEmpty())
                    answer = s.recommendations.message();
                return finish(session, request, answer, choices, currentSlots, null, tools, s.awaiting, sources);
            }
            if (!calls.isArray() || calls.size() > 3) throw AgentClient.unavailable();
            messages.add(json.convertValue(assistant, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}));
            for (JsonNode call : calls) {
                if (++callsMade > 12) break;
                String callId = call.path("id").asText("");
                if (callId.isBlank() || callId.length() > 100 || !callIds.add(callId)) throw AgentClient.unavailable();
                String name = call.path("function").path("name").asText("");
                Object result;
                try {
                    long remainingMs = (deadline - System.nanoTime()) / 1_000_000;
                    if (("ask_care_knowledge".equals(name) && remainingMs < 18000)
                            || (name.startsWith("recommend_") && remainingMs < 9000))
                        throw new IllegalArgumentException("Lượt này sắp hết thời gian. Hãy hỏi lại khách để xử lý yêu cầu riêng.");
                    JsonNode args = json.readTree(call.path("function").path("arguments").asText(""));
                    if (args == null || !args.isObject()) throw new IllegalArgumentException("Đối số cần là JSON object.");
                    resolveAgentReferences(args, refs);
                    if ("recommend_services".equals(name)) {
                        agentKeys(args, Set.of("petId","serviceIds","budget","maxDurationMinutes","priority"));
                        if (args.hasNonNull("priority") && (!args.get("priority").isTextual()
                                || !Set.of("LOW_PRICE","SHORT_DURATION","FAMILIAR_SERVICE").contains(args.get("priority").asText())))
                            throw new IllegalArgumentException("Ưu tiên không hợp lệ.");
                        // The turn derives the effective priority exclusively from this customer's message.
                    }
                    if ("search_products".equals(name)) {
                        agentKeys(args, Set.of("keyword"));
                        var found = advice.search(agentText(args, "keyword", 100));
                        tools.add(name);
                        listings.addAll(found);
                        result = Map.of("items", found, "currency", "VND");
                    } else if ("recommend_products".equals(name) || ("recommend_services".equals(name)
                            && (productIntent || shopping != null || tools.contains("search_products")))) {
                        if ("recommend_products".equals(name))
                            agentKeys(args, Set.of("petId","serviceIds","budget","categories","maxDurationMinutes"));
                        if (!productIntent && shopping == null && tools.contains("recommend_services"))
                            throw new IllegalArgumentException("Chỉ gợi ý sản phẩm khi khách có yêu cầu.");
                        var petId = agentPet(args, owned, s.petId);
                        var ids = args.hasNonNull("serviceIds") ? agentServiceIds(args.get("serviceIds"), catalog, 6) : List.<UUID>of();
                        var categories = new HashSet<String>();
                        if (args.hasNonNull("categories")) {
                            if (!args.path("categories").isArray()) throw new IllegalArgumentException("Danh mục không hợp lệ.");
                            for (var category : args.path("categories")) {
                                if (!Set.of("FOOD","CLOTHING","CARE").contains(category.asText()))
                                    throw new IllegalArgumentException("Danh mục không hợp lệ.");
                                categories.add(category.asText());
                            }
                        }
                        if (args.hasNonNull("budget")) agentInt(args.path("budget"), 1, 1_000_000_000);
                        Long limit = statedBudget;
                        if (limit == null && s.adviceByPet.containsKey(petId)) limit = s.adviceByPet.get(petId).request().budget();
                        if (limit == null || limit < 1 || limit > 1_000_000_000)
                            throw new IllegalArgumentException("Hỏi lại khách số tiền tối đa bằng số, không tự đặt ngân sách.");
                        Integer minutes = agentDuration(args.get("maxDurationMinutes"));
                        if (stated != null) {
                            minutes = stated.minutes();
                            if (!stated.needs().isEmpty()) ids = stated.needs();
                            if (!stated.categories().isEmpty()) {
                                categories.clear();
                                categories.addAll(stated.categories());
                            }
                        }
                        s.petId = petId;
                        var terms = ChatRecommendations.productTerms(request.message());
                        categories.addAll(terms.keySet());
                        var query = new Advice(!ids.isEmpty(), true, ids, categories, limit, minutes, terms);
                        invalidate(s);
                        s.awaiting = "ADVICE";
                        if (mentioned.size() <= 1) advice.rememberPreferences(s, request.message());
                        shopping = advice.suggest(session.turn(), CHAT_AGENT, owned, s, query, tools, null);
                        shoppingPet = petId;
                        shoppingServices = s.recommendations;
                        ChatRecommendations.rememberAdvice(s, query, shopping.choices());
                        if ("ADVICE_SPECIES".equals(s.awaiting))
                            return finish(session, request, shopping.text(), shopping.choices(), List.of(), null, tools, "ADVICE");
                        result = Map.of("message", shopping.text(), "options", s.adviceByPet.get(petId).options());
                    } else {
                        result = executeAgentTool(name, args, user, owned, catalog, s, tools, request.message(), session.turn());
                    }
                    if ("prepare_booking_draft".equals(name)) return draftResponse(session, request, tools);
                    if (slotSearch && "find_available_slots".equals(name) && calls.size() == 1
                            && question.matches(".*\\b(chi xem gio trong|chi tra lich|chi xem lich)\\b.*")
                            && !question.matches(".*\\b(nhap|dia chi|hotline|mo cua|tai sao|giai thich|bao lau)\\b.*"))
                        return slotReply(session, request, owned, tools);
                    if ("ask_care_knowledge".equals(name) && result instanceof Map<?, ?> advice) {
                        groundedCareAnswer = Objects.toString(advice.get("answer"), "Chưa có thông tin phù hợp.");
                        for (var source : links((Map<String, Object>) advice))
                            if (sources.stream().noneMatch(existing -> existing.url().equals(source.url()))) sources.add(source);
                        if (advice.get("urgency") != null) {
                            invalidate(s); s.serviceIds.clear(); s.awaiting = "TRIAGE";
                            return finish(session, request, String.valueOf(advice.get("answer")), List.of(), List.of(), null, tools, "TRIAGE", sources);
                        }
                        if (calls.size() == 1 && "care".equals(advice.get("mode"))
                                && !tools.contains("find_available_slots") && !tools.contains("recommend_services")
                                && !fold(request.message()).matches(".*\\b(dat lich|dat hen|book|tim gio|mua|goi y)\\b.*")) {
                            return finish(session, request, groundedCareAnswer, List.of(), List.of(), null, tools, "CARE", sources);
                        }
                    }
                } catch (IllegalArgumentException | com.fasterxml.jackson.core.JsonProcessingException error) {
                    result = Map.of("error", Objects.toString(error.getMessage(), "Đối số công cụ chưa hợp lệ."));
                }
                for (var slot : s.offers) if (!refs.containsValue(slot.id())) refs.put("t" + (refs.size() + 1), slot.id());
                messages.add(Map.of("role", "tool", "tool_call_id", callId, "content", encode(agentReferences(json.valueToTree(result), refs))));
            }
            if (callsMade > 12 || System.nanoTime() >= deadline) break;
        }
        var currentSlots = tools.contains("find_available_slots") ? s.offers : List.<Slot>of();
        if (shopping != null && shoppingPet.equals(s.petId)) {
            s.recommendations = shoppingServices;
            return finish(session, request, shopping.text(), shopping.choices(), currentSlots, null, tools, "ADVICE", sources);
        }
        var choices = session.turn().serviceChoices(s.recommendations);
        String fallback = tools.contains("search_products") ? ChatRecommendations.listingText(listings)
                : !choices.isEmpty() ? s.recommendations.message()
                : !currentSlots.isEmpty() ? "Mình tìm được các giờ trống bên dưới. Bạn chọn giờ phù hợp nhé."
                : "Mình cần thêm thông tin để tiếp tục. Bạn có thể nói rõ hơn điều bạn muốn hỏi không?";
        return finish(session, request, fallback,
                choices, currentSlots, null, tools, currentSlots.isEmpty() ? "AGENT" : "SLOT", sources);
    }

    private Map<String, Object> agentContext(State s) {
        var context = new LinkedHashMap<String, Object>();
        context.put("currentDatetime", OffsetDateTime.now(ZONE));
        context.put("timezone", ZONE.toString());
        context.put("calendar", java.util.stream.IntStream.range(0, 14).mapToObj(i -> {
            var day = LocalDate.now(ZONE).plusDays(i); return day + " " + day.getDayOfWeek();
        }).toList());
        var selection = new LinkedHashMap<String, Object>();
        selection.put("petId", s.petId); selection.put("serviceIds", s.serviceIds); selection.put("date", s.date);
        selection.put("period", s.period); selection.put("minute", s.minute); selection.put("untilMinute", s.untilMinute);
        selection.put("budget", s.budget); selection.put("maxDurationMinutes", s.maxDurationMinutes);
        selection.put("preferredStaffName", s.preferredStaffName); selection.put("bookingAlreadyCreated", s.bookingId != null);
        selection.values().removeIf(Objects::isNull);
        context.put("selection", selection);
        if (s.petId != null) {
            if (s.adviceByPet.containsKey(s.petId)) context.put("adviceMemory", s.adviceByPet.get(s.petId));
            if (s.avoidByPet.containsKey(s.petId)) context.put("avoidIngredients", s.avoidByPet.get(s.petId));
            if (s.pickyEaters.contains(s.petId)) context.put("pickyEater", true);
        }
        context.put("offeredSlots", s.offers.stream().map(o -> Map.of("id", o.id(), "startTime", o.startTime(),
                "endTime", o.endTime(), "staffName", Objects.toString(o.staffName(), ""))).toList());
        context.put("recommendations", serviceProjection(s.recommendations));
        context.put("hours", com.petcare.platform.schedule.service.ServiceHours.displayHours());
        context.put("studio", Map.of("address", ClinicFaq.ADDRESS, "phone", ClinicFaq.PHONE));
        return context;
    }

    private static List<Map<String, Object>> serviceProjection(Recommendation.Response result) {
        if (result == null) return List.of();
        return result.recommendations().stream().map(o -> Map.<String, Object>of(
                "serviceIds", o.serviceIds(), "names", o.items().stream().map(Recommendation.Item::name).toList(),
                "totalPrice", o.totalPrice(), "durationMinutes", o.durationMinutes(), "reasons", o.reasons())).toList();
    }

    private Object executeAgentTool(String name, JsonNode args, UUID user, List<Pet> owned,
                                    List<CareService> catalog, State s, List<String> tools, String customerText,
                                    ChatRecommendationWorkflow.Turn turn) {
        switch (name) {
            case "search_services_semantic" -> {
                agentKeys(args, Set.of("question"));
                if (tools.contains(name)) throw new IllegalArgumentException("Đã tìm dịch vụ trong lượt này.");
                var question = agentText(args, "question", 2000);
                tools.add(name);
                return Map.of("serviceMatches", serviceSearch.search(question));
            }
            case "get_user_pets" -> {
                agentKeys(args, Set.of()); tools.add(name);
                return owned.stream().map(ChatProfileUpdate::context).toList();
            }
            case "get_services" -> {
                agentKeys(args, Set.of()); tools.add(name);
                return catalog.stream().map(v -> Map.of("id", v.getId(), "name", v.getName(), "price", v.getBasePrice(),
                        "durationMinutes", v.getDurationMinutes(), "includedServiceIds", v.getIncludedServiceIds())).toList();
            }
            case "get_pet_care_history" -> {
                agentKeys(args, Set.of("petId")); UUID petId = agentPet(args, owned, s.petId);
                tools.add(name);
                var visits = petService.careHistory(user, petId);
                var latest = visits.isEmpty() ? null : visits.getFirst().bookingId();
                return Map.of("visits", visits.stream().limit(12).map(v -> {
                    var row = new LinkedHashMap<String, Object>(); row.put("serviceId", v.serviceId()); row.put("serviceName", v.serviceName());
                    row.put("staffName", v.staffName()); row.put("visitAt", v.visitAt()); return row;
                }).toList(), "latestServiceIds", visits.stream().filter(v -> v.bookingId().equals(latest))
                        .map(PetService.CareVisit::serviceId).distinct().toList());
            }
            case "find_available_slots" -> {
                if (s.bookingId != null) throw new IllegalArgumentException("Lịch đã tạo. Hãy mở cuộc trò chuyện mới để đặt thêm.");
                agentPreferences(args, s, owned, catalog, customerText);
                if (s.petId == null || s.serviceIds.isEmpty() || s.date == null || s.period == null)
                    throw new IllegalArgumentException("Cần đủ thú cưng, dịch vụ, ngày và buổi/giờ trước khi tra lịch.");
                var selected = BookingChatSelection.selected(s.serviceIds, catalog);
                if (selected.size() != s.serviceIds.size()) throw new IllegalArgumentException("Một dịch vụ vừa ngừng nhận đặt. Hãy lấy lại danh mục.");
                int duration = selected.stream().mapToInt(CareService::getDurationMinutes).sum();
                if (duration > (s.maxDurationMinutes == null ? 210 : s.maxDurationMinutes))
                    throw new IllegalArgumentException("Dịch vụ vượt thời lượng tối đa. Hãy đổi dịch vụ hoặc giới hạn.");
                if (s.budget != null && selected.stream().map(CareService::getBasePrice).reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(s.budget) > 0)
                    throw new IllegalArgumentException("Giá niêm yết vượt ngân sách. Hãy gọi Recommendation hoặc hỏi khách điều chỉnh.");
                s.offers = agentSlots(s, tools);
                if (s.offers.isEmpty()) {
                    var other = BookingChatLanguage.alternative(customerText, LocalDate.now(ZONE));
                    if (other != null && !other.date().equals(s.date)) {
                        s.date = other.date();
                        if (other.period() != null) {
                            s.period = other.period();
                            s.minute = other.minute();
                            s.untilMinute = other.untilMinute();
                        }
                        tools.add("alternative_date");
                        s.offers = agentSlots(s, tools);
                    }
                }
                s.awaiting = "SLOT";
                var offered = s.offers.stream().map(o -> Map.of("id", o.id(), "start", o.startTime().toLocalTime(),
                        "end", o.endTime().toLocalTime(), "staffName", Objects.toString(o.staffName(), ""))).toList();
                return Map.of("date", s.date.toString(), "slots", offered, "message", s.offers.isEmpty()
                        ? "Không có giờ phù hợp. Chỉ thử ngày/buổi/nhân viên khác khi khách cho phép."
                        : "Chỉ dùng slotId từ danh sách này. Nếu khách đã nhờ chọn giờ sớm nhất và chuẩn bị nháp, gọi prepare_booking_draft ngay.");
            }
            case "recommend_services" -> {
                if (s.bookingId != null) throw new IllegalArgumentException("Hãy mở cuộc trò chuyện mới để so sánh dịch vụ.");
                UUID petId = agentPet(args, owned, s.petId);
                var ids = agentServiceIds(args.get("serviceIds"), catalog, 6);
                var intent = ChatRecommendations.parse(customerText, null, () -> catalog);
                if (intent != null && !intent.needs().isEmpty()) {
                    boolean compare = names(customerText, "so sanh");
                    boolean incompatible = intent.needs().stream().anyMatch(id ->
                            !Collections.disjoint(CareService.conflictsOf(id), ids));
                    if (incompatible || (!compare && !new HashSet<>(intent.needs()).equals(new HashSet<>(ids))))
                        throw new IllegalArgumentException("Công cụ phải dùng đúng dịch vụ khách đã chọn.");
                }
                if (catalog.stream().anyMatch(v -> ids.contains(v.getId()) && !v.getIncludedServiceIds().isEmpty()))
                    throw new IllegalArgumentException("Recommendation cần nhu cầu là dịch vụ lẻ; hãy chọn ID các thành phần thay vì ID combo.");
                var statedBudget = ChatRecommendations.statedBudget(customerText);
                BigDecimal budget = statedBudget != null && statedBudget >= 0 && statedBudget <= 1_000_000_000
                        ? BigDecimal.valueOf(statedBudget) : args.has("budget") ? agentBudget(args.get("budget")) : s.budget;
                Integer duration = args.has("maxDurationMinutes") ? agentDuration(args.get("maxDurationMinutes")) : s.maxDurationMinutes;
                if (intent != null && intent.minutes() != null) duration = intent.minutes();
                var result = turn.recommend(CHAT_AGENT, petId, ids, budget, duration, false);
                s.petId = petId; s.serviceIds.clear(); invalidate(s);
                s.recommendations = result; s.budget = budget; s.maxDurationMinutes = duration; tools.add(name);
                s.advice = new Advice(true, false, ids, Set.of(), budget == null ? null : budget.longValue(), duration, Map.of());
                ChatRecommendations.rememberAdvice(s, s.advice, ChatRecommendations.serviceChoices(result));
                return Map.of("recommendations", serviceProjection(result), "message", result.message());
            }
            case "prepare_booking_draft" -> {
                agentKeys(args, Set.of("slotId"));
                if (s.bookingId != null || s.petId == null || s.serviceIds.isEmpty() || s.date == null || s.period == null)
                    throw new IllegalArgumentException("Chưa đủ thông tin để chuẩn bị nháp.");
                UUID slotId = UUID.fromString(agentText(args, "slotId", 100));
                if (s.offers.stream().noneMatch(o -> o.id().equals(slotId))) throw new IllegalArgumentException("Chỉ chọn giờ vừa được tra trong phiên này.");
                var slot = findSlots(s, tools).stream().filter(o -> o.id().equals(slotId)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Giờ vừa hết chỗ. Hãy tra lại lịch."));
                s.draft = prepare(s, pet(s, owned), catalog, slot, user, tools); s.awaiting = "CONFIRM"; tools.add(name);
                return Map.of("ready", true);
            }
            case "ask_care_knowledge" -> {
                agentKeys(args, Set.of("question"));
                String question = agentText(args, "question", 2000);
                // Retain the original species and topic when the model paraphrases a clear care request.
                if (CareIntentClassifier.isRoutineCareQuestion(customerText)
                        && !fold(customerText).matches(".*\\b(dat lich|dat hen|book|tim gio|mua|goi y)\\b.*"))
                    question = customerText;
                var result = care.respond(user, question, null, s.petId);
                tools.add(name);
                if ("care".equals(result.get("mode"))) tools.add("public_care");
                return result;
            }
            default -> throw new IllegalArgumentException("Công cụ không được phép: " + name);
        }
    }

    private List<Slot> agentSlots(State s, List<String> tools) {
        return findSlots(s, tools).stream()
                .filter(o -> inPeriod(s.period, s.minute, s.untilMinute, o.startTime().toLocalTime()))
                .filter(o -> s.preferredStaffName == null || fold(o.staffName()).contains(fold(s.preferredStaffName)))
                .sorted(Comparator.comparing(Slot::startTime)).limit(6).toList();
    }

    private void agentPreferences(JsonNode args, State s, List<Pet> owned, List<CareService> catalog, String text) {
        agentKeys(args, Set.of("petId", "serviceIds", "date", "period", "minute", "untilMinute", "budget", "maxDurationMinutes", "preferredStaffName"));
        if (args.isEmpty()) {
            BookingChatSelection.checkSlotSelection(text, catalog, s.serviceIds, s.serviceIds);
            return;
        }
        var next = decode(encode(s), State.class);
        if (args.hasNonNull("petId")) next.petId = agentPet(args, owned, s.petId);
        if (args.hasNonNull("serviceIds")) {
            var ids = agentServiceIds(args.get("serviceIds"), catalog, 10); next.serviceIds.clear();
            ids.forEach(id -> BookingChatSelection.add(next.serviceIds, catalog.stream().filter(v -> v.getId().equals(id)).findFirst().orElseThrow(), catalog));
        }
        BookingChatSelection.checkSlotSelection(text, catalog, s.serviceIds, next.serviceIds);
        if (args.hasNonNull("date")) {
            try { next.date = LocalDate.parse(agentText(args, "date", 10)); }
            catch (java.time.DateTimeException error) { throw new IllegalArgumentException("Ngày ISO chưa hợp lệ."); }
        }
        if (next.date != null && (next.date.isBefore(LocalDate.now(ZONE)) || next.date.isAfter(LocalDate.now(ZONE).plusDays(13))))
            throw new IllegalArgumentException("Ngày phải nằm trong 14 ngày từ hôm nay.");
        if (args.hasNonNull("period")) {
            next.period = agentText(args, "period", 20);
            if (!Set.of("MORNING", "AFTERNOON", "ANY", "NOON", "EVENING", "TIME").contains(next.period))
                throw new IllegalArgumentException("Buổi/giờ không hợp lệ.");
            if (!"TIME".equals(next.period)) { next.minute = null; next.untilMinute = null; }
        }
        if (args.hasNonNull("minute")) next.minute = agentInt(args.get("minute"), 0, 1439);
        if (args.hasNonNull("untilMinute")) next.untilMinute = agentInt(args.get("untilMinute"), 1, 1440);
        if ("TIME".equals(next.period) && (next.minute == null || (next.untilMinute != null && next.untilMinute <= next.minute)))
            throw new IllegalArgumentException("Cần giờ cụ thể hợp lệ hoặc khoảng giờ tăng dần.");
        if (args.has("budget")) next.budget = agentBudget(args.get("budget"));
        if (args.has("maxDurationMinutes")) next.maxDurationMinutes = agentDuration(args.get("maxDurationMinutes"));
        if (args.has("preferredStaffName")) next.preferredStaffName = args.get("preferredStaffName").isNull() ? null : agentText(args, "preferredStaffName", 100);
        s.petId = next.petId; s.serviceIds = next.serviceIds; s.date = next.date; s.period = next.period;
        s.minute = next.minute; s.untilMinute = next.untilMinute; s.budget = next.budget;
        s.maxDurationMinutes = next.maxDurationMinutes; s.preferredStaffName = next.preferredStaffName;
        s.recommendations = null; invalidate(s);
    }

    private static void agentKeys(JsonNode args, Set<String> allowed) {
        args.fieldNames().forEachRemaining(key -> { if (!allowed.contains(key)) throw new IllegalArgumentException("Trường công cụ không được phép: " + key); });
    }
    // Compact references keep tool rounds below provider token limits; Java still resolves and validates every ID.
    private JsonNode agentReferences(JsonNode value, Map<String, UUID> refs) {
        if (value.isObject()) {
            var object = (com.fasterxml.jackson.databind.node.ObjectNode) value;
            object.fieldNames().forEachRemaining(key -> object.set(key, agentReferences(object.get(key), refs)));
        } else if (value.isArray()) {
            var array = (com.fasterxml.jackson.databind.node.ArrayNode) value;
            for (int i = 0; i < array.size(); i++) array.set(i, agentReferences(array.get(i), refs));
        } else if (value.isTextual() && value.asText().length() == 36) {
            for (var entry : refs.entrySet()) if (entry.getValue().toString().equals(value.asText())) return json.getNodeFactory().textNode(entry.getKey());
        }
        return value;
    }
    private void resolveAgentReferences(JsonNode args, Map<String, UUID> refs) {
        var object = (com.fasterxml.jackson.databind.node.ObjectNode) args;
        for (String key : List.of("petId", "slotId"))
            if (args.hasNonNull(key) && refs.containsKey(args.get(key).asText())) object.put(key, refs.get(args.get(key).asText()).toString());
        if (args.path("serviceIds").isArray()) {
            var values = (com.fasterxml.jackson.databind.node.ArrayNode) args.get("serviceIds");
            for (int i = 0; i < values.size(); i++) if (refs.containsKey(values.get(i).asText())) values.set(i, json.getNodeFactory().textNode(refs.get(values.get(i).asText()).toString()));
        }
    }
    private static String agentText(JsonNode args, String key, int max) {
        JsonNode value = args.get(key);
        if (value == null || !value.isTextual() || value.asText().isBlank() || value.asText().length() > max)
            throw new IllegalArgumentException("Thiếu hoặc sai trường " + key);
        return value.asText().trim();
    }
    private static int agentInt(JsonNode value, int min, int max) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < min || value.asInt() > max)
            throw new IllegalArgumentException("Giới hạn số chưa hợp lệ.");
        return value.asInt();
    }
    private static Integer agentDuration(JsonNode value) { return value == null || value.isNull() ? null : agentInt(value, 15, 210); }
    private static BigDecimal agentBudget(JsonNode value) {
        if (value == null || value.isNull()) return null;
        if (!value.isNumber() || value.decimalValue().signum() < 0 || value.decimalValue().compareTo(BigDecimal.valueOf(1_000_000_000)) > 0)
            throw new IllegalArgumentException("Ngân sách chưa hợp lệ.");
        return value.decimalValue();
    }
    private static UUID agentPet(JsonNode args, List<Pet> owned, UUID fallback) {
        UUID id = args.hasNonNull("petId") ? UUID.fromString(agentText(args, "petId", 100)) : fallback;
        if (id == null || owned.stream().noneMatch(p -> p.getId().equals(id))) throw new IllegalArgumentException("Chọn một thú cưng trong danh sách của khách hiện tại.");
        return id;
    }
    private static List<UUID> agentServiceIds(JsonNode values, List<CareService> catalog, int limit) {
        if (values == null || !values.isArray() || values.isEmpty() || values.size() > limit) throw new IllegalArgumentException("Danh sách dịch vụ chưa hợp lệ.");
        var result = new ArrayList<UUID>();
        var labels = new HashSet<String>();
        for (JsonNode value : values) {
            if (!value.isTextual()) throw new IllegalArgumentException("ID dịch vụ chưa hợp lệ.");
            UUID id = UUID.fromString(value.asText());
            var service = catalog.stream().filter(v -> v.getId().equals(id)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Dịch vụ không còn khả dụng."));
            if (!labels.add(fold(service.getName())))
                throw new IllegalArgumentException("Có dịch vụ trùng tên. Không cộng cả hai. Hãy hỏi khách chọn một dịch vụ theo giá và thời lượng.");
            result.add(id);
        }
        return result;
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

    private void resetBooking(State s) {
        invalidate(s);
        s.serviceIds.clear();
        s.date = null; s.period = null; s.minute = null; s.untilMinute = null;
        s.budget = null; s.maxDurationMinutes = null; s.preferredStaffName = null;
        s.advice = null; s.recommendations = null; s.lastServiceInquiry = null;
        s.historyQuestion = null; s.awaiting = null;
        s.offeredOptions = null; s.planComponents = null;
    }

    private static int ordinal(String q) {
        var match = java.util.regex.Pattern.compile("^(?:(?:dat|chon|lay) )?(?:cai|khung|gio|khung gio|goi|phuong an) thu (mot|nhat|hai|ba|tu|nam|sau)(?: nhe| luon)?$").matcher(q);
        if (!match.matches()) return -1;
        return switch (match.group(1)) {
            case "mot","nhat" -> 0;
            case "hai" -> 1;
            case "ba" -> 2;
            case "tu" -> 3;
            case "nam" -> 4;
            default -> 5;
        };
    }

    private Choice referencedPlan(Session session, String text) {
        String q = fold(text).replaceAll("[.!]+$", "");
        if (session.lastResponse() == null || !q.matches("^(dat|chon|lay) (cai|goi|phuong an) .*")) return null;
        int index = ordinal(q);
        if (index < 0) return null;
        var last = decode(session.lastResponse(), Response.class);
        if (!last.slots().isEmpty()) return null;
        var plans = last.choices().stream().filter(c -> "PLAN".equals(c.action())).toList();
        return index < plans.size() ? plans.get(index) : null;
    }

    // Handle unambiguous edits before a menu, recommendation or agent can consume the turn.
    private Response bookingContext(Session session, Request request, UUID user, List<Pet> owned,
                                    List<Pet> pets, UUID inquiry, List<String> tools) {
        State s = session.state();
        String text = request.message();
        String q = fold(text).replaceAll("[.!?,]+$", "");
        if (q.matches("(bat dau lai|dat lich moi|xoa lua chon|huy ban nhap|khong dat nua|dung dat lich)")) {
            resetBooking(s);
            if (q.matches("bat dau lai|dat lich moi|xoa lua chon")) s.messages.clear();
            s.petId = owned.size() == 1 ? owned.getFirst().getId() : null;
            return finish(session, request, "Mình đã bỏ các lựa chọn tạm. Chưa tạo lịch nào.", List.of(), List.of(), null, tools, "START");
        }
        int index = ordinal(q);
        if ("SLOT".equals(s.awaiting) && !s.offers.isEmpty() && session.lastResponse() != null
                && index >= 0 && !q.contains("goi") && !q.contains("phuong an")) {
            var last = decode(session.lastResponse(), Response.class);
            if (index < last.slots().size() && last.slots().equals(s.offers)) {
                var id = s.offers.get(index).id();
                var catalog = getServices(tools).stream().filter(RecommendationService::bookable).toList();
                if (s.petId == null || s.serviceIds.isEmpty() || BookingChatSelection.selected(s.serviceIds,catalog).size() != s.serviceIds.size()) return null;
                var slot = findSlots(s,tools).stream().filter(v -> id.equals(v.id())).findFirst();
                invalidate(s);
                if (slot.isEmpty()) return suggest(session,request,user,owned,catalog,tools,"Giờ vừa hết chỗ. ");
                s.draft = prepare(s,pet(s,owned),catalog,slot.get(),user,tools);
                s.awaiting = "CONFIRM";
                return draftResponse(session,request,tools);
            }
        }
        if (index >= 0) return finish(session,request,"Bạn chọn lại trong danh sách mới nhất nhé.",List.of(),List.of(),null,tools,"CLARIFY");
        boolean active = !s.serviceIds.isEmpty() && s.advice == null;
        if (active && (q.matches("^(?:a |a ma )?(?:shop |ben minh |petcare )?co (?:dich vu |goi )?.+ khong(?: a)?$")
                || q.matches("^(?:cai|goi|dich vu) do (?:mat bao lau|gia bao nhieu|bao nhieu tien)$"))) {
            var items = getServices(tools).stream().filter(RecommendationService::bookable).toList();
            var mentioned = BookingChatSelection.mentions(text,items);
            var target = items.stream().filter(v -> q.contains(" do ")
                    ? v.getId().equals(inquiry != null ? inquiry : s.serviceIds.getLast())
                    : mentioned.services().size() == 1 && !mentioned.clarify() && names(text,v.getName())).findFirst();
            if (target.isPresent()) {
                s.lastServiceInquiry = target.get().getId();
                return finish(session,request,new ClinicFaq.ServiceDetail(target.get(),true,true).answer(),
                        List.of(),List.of(),null,tools,"SERVICE_INFO",
                        List.of(new Source(ClinicFaq.CATALOG.get("header"),ClinicFaq.CATALOG.get("sourceUrl"))));
            }
        }
        if (q.matches(".*\\b(khong|huy|lich su|bao nhieu|bao lau|goi y|de xuat|so sanh|con trong|gio trong|may gio|gia|khac|hoac|lich hen cua|da dat)\\b.*")
                || text.contains("?") || confirms(text)) return null;
        boolean booking = q.matches(".*\\b(dat|book|hen lich)\\b.*");
        boolean add = active && q.matches(".*\\bthem\\b.*");
        boolean undo = active && q.matches("bo (cai |dich vu )?vua them( di)?");
        boolean refer = inquiry != null && (booking || add) && q.matches(".*\\b(cai do|goi do|dich vu do|luon)\\b.*");
        var when = parse(text, LocalDate.now(ZONE));
        Long budget = ChatRecommendations.statedBudget(text);
        boolean timeEdit = active && (when.dateMentioned() || when.timeMentioned())
                && q.matches("^(?:minh |toi |thoi )?(?:doi |chuyen |con |vao |luc |ngay |hom nay|mai|sang|chieu|buoi |thu |chu nhat|\\d).*");
        boolean limit = active && budget != null && q.matches("^(ngan sach|toi da|duoi).*");
        if (!booking && !add && !undo && !timeEdit && !limit) return null;
        var catalog = getServices(tools).stream().filter(RecommendationService::bookable).toList();
        var mention = BookingChatSelection.mentions(text, catalog);
        if (mention.clarify() || pets.size() > 1 || q.matches(".*\\b(nhan vien|uu tien|dat lai|dat ho)\\b.*")) return null;
        if (pets.isEmpty() && q.matches(".*\\bcho (?:be )?(?!minh\\b|toi\\b)[a-z0-9]+.*")) return null;
        if (booking && q.matches(".*\\b(san pham|thuc an|do choi|don hang|mua)\\b.*")) return null;
        if (booking && !refer && mention.services().isEmpty() && !q.matches(".*\\bdat lich\\b.*")) return null;
        if (booking && mention.services().isEmpty() && !refer && (active || s.advice != null || !when.dateMentioned() && !when.timeMentioned())) return null;
        if (add && !refer && mention.services().isEmpty() && !undo) return null;
        if (timeEdit && !mention.services().isEmpty() && !booking && !add) return null;
        if (s.serviceIds.removeIf(id -> catalog.stream().noneMatch(v -> v.getId().equals(id)))) {
            invalidate(s);
            return serviceMenu(session, request, catalog, tools, "Một dịch vụ đã ngừng cung cấp. ");
        }
        if (when.error() != null) {
            invalidate(s);
            return finish(session,request,when.error(),List.of(),List.of(),null,tools,"CLARIFY");
        }
        if (pets.size() == 1) s.petId = pets.getFirst().getId();
        // Carry a chosen slot into an edit only. Expired drafts must retain the original search window.
        if (s.draft != null && s.draft.expiresAt().isAfter(Instant.now()) && !when.timeMentioned()) {
            var start = s.draft.slot().startTime().atZoneSameInstant(ZONE);
            s.period = "TIME";
            s.minute = start.getHour() * 60 + start.getMinute();
            s.untilMinute = null;
        }
        if (when.dateMentioned()) s.date = when.date();
        if (when.timeMentioned()) {
            s.period = when.period(); s.minute = when.minute(); s.untilMinute = when.untilMinute();
        }
        if (budget != null && budget > 0) s.budget = BigDecimal.valueOf(budget);
        invalidate(s);
        s.advice = null; s.recommendations = null;
        if (undo) {
            if (s.serviceIds.size() < 2) return serviceMenu(session,request,catalog,tools,"Bạn chọn dịch vụ muốn bỏ nhé. ");
            s.serviceIds.removeLast();
        } else if (refer || !mention.services().isEmpty()) {
            var chosen = mention.services().isEmpty()
                    ? catalog.stream().filter(v -> v.getId().equals(inquiry)).toList() : mention.services();
            if (chosen.isEmpty()) return serviceMenu(session,request,catalog,tools,"Dịch vụ vừa hỏi không còn trong danh mục. ");
            if (!add) s.serviceIds.clear();
            chosen.forEach(v -> BookingChatSelection.add(s.serviceIds,v,catalog));
        }
        return suggest(session,request,user,owned,catalog,tools,"");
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
        Session session=lock(user,request.conversationId(),request);
        var prior = replay(session, request);
        if (prior != null) return prior;
        if(session.state().bookingId!=null) return finish(session,request,"Lịch đã được tạo.",List.of(),List.of(),bookings.get(user,session.state().bookingId),List.of());
        invalidate(session.state());
        List<String> tools=new ArrayList<>();
        return suggest(session,request,user,getUserPets(user,tools),getServices(tools),tools,"Lịch hoặc giá vừa thay đổi nên chưa tạo lịch. Mình kiểm tra lại các lựa chọn cho bạn. ");
    }
    @Transactional(readOnly=true)
    public Response get(UUID user,UUID id) {
        var values=jdbc.query("SELECT last_response FROM booking_chat_sessions WHERE id=? AND customer_id=? AND expires_at>now()",(rs,i)->rs.getString(1),id,user);
        if(values.isEmpty() || values.getFirst()==null) throw new ResourceNotFoundException("Conversation",id);
        Response response=decode(values.getFirst(),Response.class);
        return feedback.refresh(user, response, true, response.booking() == null ? null : bookings.get(user,response.booking().id()));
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
        var turn = session.turn();
        choices = turn.finish(s, choices);
        if (session.lastRequest() != null) s.usedRequestIds.add(requestTag(session.lastRequest()));
        Response response=new Response(session.id(),session.revision()+1,OffsetDateTime.now(ZONE),stage,answer,choices,slots,
                stage.startsWith("PROFILE_") || Set.of("CARE_HISTORY","PRICE","STUDIO_INFO","SERVICE_INFO","CARE","AGENT_BUSY").contains(stage)
                        ? null : s.draft,booking,List.copyOf(s.messages),List.copyOf(tools),s.petId,
                feedback.selected(turn.customer, session.id(), turn.selection()),
                "START".equals(request.action()) ? feedback.pending(turn.customer) : List.of());
        jdbc.update("UPDATE booking_chat_sessions SET revision=?,state=?,last_request_id=?,last_request_hash=?,last_response=?,confirmed_booking_id=?,updated_at=now() WHERE id=?",
                response.revision(),encode(s),request.requestId(),sha256(encode(request)),encode(response),s.bookingId,session.id());
        return response;
    }
}
