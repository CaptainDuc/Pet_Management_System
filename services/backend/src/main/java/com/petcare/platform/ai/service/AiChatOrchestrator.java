package com.petcare.platform.ai.service;

import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AiChatOrchestrator {
    public static final String DISCLAIMER = "Nội dung chưa được bác sĩ thú y xác nhận. Thông tin chỉ để tham khảo, không thay thế thăm khám và chẩn đoán của bác sĩ thú y.";
    private static final String NO_CARE_SOURCE = "Chưa có tài liệu phù hợp cho câu hỏi này. Với vấn đề sức khỏe, bạn nên hỏi bác sĩ thú y.";
    private static final String MEDICATION_SOURCE = "https://www.fda.gov/animal-veterinary/animal-health-literacy/medications-your-pet-questions-your-vet";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final AiService existingAi;
    private final PetRepository pets;
    private final CareServiceRepository services;
    private final TriageConversationStore conversations;
    private final CareHistoryChat history;
    private final boolean homeMonitoringApproved;
    private final boolean clinicalReviewReady;
    private final TriageClassifier triage = new TriageClassifier();
    private final ClinicFaq faq = new ClinicFaq();

    public AiChatOrchestrator(AiService existingAi, PetRepository pets, CareServiceRepository services,
                              TriageConversationStore conversations, CareHistoryChat history,
                              @Value("${app.ai.home-monitoring-approved:false}") boolean homeMonitoringApproved,
                              @Value("${app.ai.clinical-review-ready:false}") boolean clinicalReviewReady) {
        this.existingAi = existingAi;
        this.pets = pets;
        this.services = services;
        this.conversations = conversations;
        this.history = history;
        this.homeMonitoringApproved = homeMonitoringApproved;
        this.clinicalReviewReady = clinicalReviewReady;
    }

    public Map<String, Object> respond(UUID userId, String question, UUID conversationId, UUID petId) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        UUID id = conversationId == null ? UUID.randomUUID() : conversationId;
        if (question == null || question.isBlank()) return base("error", "Vui lòng nhập câu hỏi.", id);
        String q = question.trim();
        List<Pet> ownedPets = pets.findByOwnerIdAndActiveTrue(userId);
        Pet selected = petId == null ? (ownedPets.size() == 1 ? ownedPets.get(0) : null)
                : ownedPets.stream().filter(pet -> pet.getId().equals(petId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Pet does not belong to user"));

        // Evaluate the current message before FAQ and Redis: danger must survive a lost conversation state.
        if ("emergency".equals(triage.evaluate(q, null, null, 0, false).urgency())) {
            return triageAnswer("emergency", id, ClinicFaq.EMERGENCY,
                    List.of());
        }

        String social = BookingChatLanguage.socialReply(q);
        if (social != null) return base("faq", social, id);
        TriageConversationStore.State previous = null;
        if (conversationId != null) {
            try {
                previous = conversations.load(userId, id);
            } catch (Exception error) {
                return triageAnswer("same_day", id,
                        ClinicFaq.SAME_DAY, List.of());
            }
        }
        if (previous == null && CareHistoryChat.asked(q) && !triage.looksLikeSymptoms(q)
                && !CareIntentClassifier.asksForTreatment(q)) {
            Pet target = CareHistoryChat.resolve(q, ownedPets, petId);
            if (target != null) {
                var summary = history.summary(userId, target, q);
                var result = base("care_history", summary.answer(), id);
                result.put("petId", target.getId());
                result.put("serviceIds", summary.serviceIds());
                return result;
            }
            return base("care_history_pet", ownedPets.isEmpty() ? "Bạn chưa có hồ sơ thú cưng để tra lịch sử chăm sóc."
                    : "Bạn muốn xem ghi nhận của bé nào? Chọn một hồ sơ và gửi lại câu hỏi. Nếu có ghi tên bé, bạn kiểm tra giúp mình tên trong hồ sơ nhé.", id);
        }

        if (previous != null || triage.looksLikeSymptoms(q)) {
            String details = previous == null ? q : previous.text() + " " + q;
            Integer age = selected == null || selected.getDateOfBirth() == null ? null
                    : Math.max(0, (int) java.time.temporal.ChronoUnit.MONTHS.between(
                            selected.getDateOfBirth(), LocalDate.now(ZONE)));
            var decision = triage.evaluate(details, selected == null ? null : selected.getSpecies(), age,
                    previous == null ? 0 : previous.prompts(), homeMonitoringApproved);
            if (decision.urgency() == null) {
                try {
                    conversations.save(userId, id, new TriageConversationStore.State(details,
                            previous == null ? 1 : previous.prompts() + 1));
                } catch (Exception error) {
                    return triageAnswer("same_day", id, ClinicFaq.SAME_DAY,
                            List.of());
                }
                return triageAnswer(null, id, "Để phân loại an toàn, vui lòng cho biết: "
                        + String.join(", ", decision.missing()) + ".", decision.missing());
            }
            if (previous != null) {
                try { conversations.clear(userId, id); } catch (Exception ignored) { /* TTL also expires it. */ }
            }
            String answer = switch (decision.urgency()) {
                case "emergency" -> ClinicFaq.EMERGENCY;
                case "home_monitor" -> "Có thể theo dõi sát tại nhà trong thời gian ngắn. Nếu triệu chứng tăng hoặc xuất hiện dấu hiệu nguy hiểm, hãy đi khám ngay.";
                default -> ClinicFaq.SAME_DAY;
            };
            var result = triageAnswer(decision.urgency(), id, answer, List.of());
            if (!"emergency".equals(decision.urgency()) && clinicalReviewReady
                    && CareIntentClassifier.isCareQuestion(q)) {
                appendCare(result, q, selected);
            }
            return result;
        }

        if (ClinicFaq.asksEmergency(q)) return base("referral", ClinicFaq.EMERGENCY_INFO, id);
        if (ClinicFaq.requestsVetService(q)) return base("referral", ClinicFaq.VET_REFERRAL, id);

        if (CareIntentClassifier.asksForTreatment(q)) {
            var result = base("care", "", id);
            appendCare(result, q, selected);
            return result;
        }

        List<CareService> catalog = services.findAll();
        var faqAnswer = faq.answer(q, catalog == null ? List.of() : catalog);
        if (faqAnswer.isPresent()) {
            var answer = base("faq", String.valueOf(faqAnswer.get().get("answer")), id);
            answer.put("sources", faqAnswer.get().get("sources"));
            if (clinicalReviewReady && TriageClassifier.normalize(q)
                    .matches(".*(lich tiem|tiem phong|tiem chung|chich ngua|vac xin|vaccine|so tiem).*")) {
                List<?> directSources = (List<?>) faqAnswer.get().get("sources");
                if (directSources.isEmpty()) {
                    answer.put("answer", "Lịch tiêm phù hợp phụ thuộc loài, tuổi, sức khỏe và các mũi đã tiêm. "
                            + "Hãy mang sổ tiêm đến cơ sở thú y để bác sĩ thú y xem và lập lịch riêng cho thú cưng.");
                    answer.put("sources", List.of(ClinicFaq.VACCINATION));
                }
            }
            if (answer.get("sources") instanceof List<?> sources && sources.contains(ClinicFaq.CATALOG)) {
                var target = CareHistoryChat.resolve(q, ownedPets, petId);
                answer.put("petId", target == null ? null : target.getId());
                for (String field : List.of("serviceIds", "serviceOptions")) {
                    if (faqAnswer.get().containsKey(field)) answer.put(field, faqAnswer.get().get(field));
                }
            }
            return answer;
        }

        String normalized = TriageClassifier.normalize(q);
        boolean bookingIntent = normalized.matches(".*(dat lich|dat hen|dat lai|book lich).*");
        if (bookingIntent) {
            var result = base("booking", ownedPets.isEmpty()
                    ? "Bạn cần thêm hồ sơ thú cưng trước khi đặt lịch chăm sóc."
                    : "Bạn có thể tiếp tục sang đặt lịch để kiểm tra dịch vụ và giờ còn trống.", id);
            addBookingContext(result, q, ownedPets, petId, catalog);
            return result;
        }
        if ((clinicalReviewReady && CareIntentClassifier.isCareQuestion(q)) || CareIntentClassifier.isRoutineCareQuestion(q)) {
            var result = base("care", "", id);
            appendCare(result, q, selected);
            return result;
        }
        if (ServiceSearch.relevant(q) && !triage.looksLikeSymptoms(q) && !ChatRecommendations.productIntent(q)) {
            var matches = existingAi.serviceKnowledge(q);
            if (!matches.isEmpty()) {
                var response = base("faq", "Bạn có thể tham khảo các dịch vụ sau.\n" +
                        matches.stream().limit(3).map(ServiceSearch.Match::answer)
                                .collect(java.util.stream.Collectors.joining("\n")), id);
                response.put("sources", List.of(ClinicFaq.CATALOG));
                return response;
            }
        }
        return base("faq", "Chưa có tài liệu phù hợp đã được duyệt. PetCare hỗ trợ các câu hỏi về dịch vụ chăm sóc. Với vấn đề sức khỏe, hãy liên hệ bác sĩ thú y.", id);
    }

    private void addBookingContext(Map<String, Object> result, String question, List<Pet> ownedPets, UUID petId, List<CareService> catalog) {
        var target = CareHistoryChat.resolve(question, ownedPets, petId);
        result.put("petId", target == null ? null : target.getId());
        var active = catalog == null ? List.<CareService>of() : catalog.stream().filter(CareService::isActive)
                .filter(s -> !ClinicFaq.isClinicalService(s.getName())).toList();
        var mentions = BookingChatSelection.mentions(question, active);
        if (!mentions.clarify() && !mentions.services().isEmpty())
            result.put("serviceIds", mentions.services().stream().map(CareService::getId).toList());
    }

    private void appendCare(Map<String, Object> result, String question, Pet selected) {
        String prefix = String.valueOf(result.get("answer"));
        if (CareIntentClassifier.asksForTreatment(question)) {
            result.put("answer", (prefix.isBlank() ? "" : prefix + " ")
                    + "Thuốc và liều dùng cần bác sĩ thú y quyết định theo từng thú cưng; vui lòng hỏi bác sĩ trước khi sử dụng.");
            result.put("sources", List.of(ClinicFaq.source("FDA – Những câu nên hỏi bác sĩ về thuốc cho thú cưng", MEDICATION_SOURCE)));
            return;
        }
        Map<String, Object> knowledge = existingAi.askPublicCare(question, selected == null ? null : selected.getSpecies());
        Object sourceValue = knowledge.get("sources");
        if (sourceValue instanceof List<?> sources && !sources.isEmpty() && sources.stream().allMatch(AiChatOrchestrator::hasPublicLink)
                && knowledge.get("answer") instanceof String advice && !advice.isBlank() && !CareIntentClassifier.containsDose(advice)) {
            result.put("answer", prefix.isBlank() ? advice : prefix + "\n\nThông tin chăm sóc chung: " + advice);
            result.put("sources", sources);
        } else {
            result.put("answer", prefix.isBlank() ? NO_CARE_SOURCE : prefix + "\n\n" + NO_CARE_SOURCE);
        }
    }

    private static boolean hasPublicLink(Object source) {
        if (!(source instanceof Map<?, ?> item)) return false;
        Object value = item.containsKey("sourceUrl") ? item.get("sourceUrl") : item.get("sourceFile");
        if (!(value instanceof String link)) return false;
        try {
            URI uri = URI.create(link);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535 && !uri.getRawAuthority().endsWith(":");
        } catch (IllegalArgumentException invalidUrl) {
            return false;
        }
    }

    private Map<String, Object> base(String mode, String answer, UUID id) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        result.put("answer", answer);
        result.put("status", "success");
        result.put("urgency", null);
        result.put("conversationId", id);
        result.put("followUpQuestions", List.of());
        result.put("sources", List.of());
        result.put("disclaimer", DISCLAIMER);
        return result;
    }

    private Map<String, Object> triageAnswer(String urgency, UUID id, String answer,
                                              List<String> questions) {
        Map<String, Object> result = base("triage", answer, id);
        result.put("urgency", urgency);
        result.put("followUpQuestions", questions);
        return result;
    }
}
