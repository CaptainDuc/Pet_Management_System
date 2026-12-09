package com.petcare.platform.ai.service;

import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AiChatOrchestrator {
    public static final String DISCLAIMER = "Bản demo môn học, nội dung chưa được bác sĩ thú y xác nhận. Thông tin chỉ để tham khảo, không thay thế thăm khám và chẩn đoán của bác sĩ thú y.";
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

        if (CareHistoryChat.asked(q)) {
            Pet target = CareHistoryChat.resolve(q, ownedPets, petId);
            if (target != null) return base("care_history", history.answer(userId, target, q), id);
            return base("care_history_pet", ownedPets.isEmpty() ? "Bạn chưa có hồ sơ thú cưng để tra lịch sử chăm sóc."
                    : "Bạn muốn xem ghi nhận của bé nào? Chọn một hồ sơ và gửi lại câu hỏi. Nếu có ghi tên bé, bạn kiểm tra giúp mình tên trong hồ sơ nhé.", id);
        }

        TriageConversationStore.State previous = null;
        if (conversationId != null) {
            try {
                previous = conversations.load(userId, id);
            } catch (Exception error) {
                return triageAnswer("same_day", id,
                        ClinicFaq.SAME_DAY, List.of());
            }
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
                    answer.put("sources", List.of(Map.of("sourceFile", "clinic-vaccination-demo-v1.md")));
                }
            }
            return answer;
        }

        String normalized = TriageClassifier.normalize(q);
        boolean bookingIntent = normalized.matches(".*(dat lich|dat hen|book lich).*");
        if (bookingIntent) {
            return base("booking", ownedPets.isEmpty()
                    ? "Bạn cần thêm hồ sơ thú cưng trước khi đặt lịch chăm sóc."
                    : "Chọn mục Đặt lịch qua chat để chọn thú cưng, dịch vụ và giờ còn trống.", id);
        }
        if (clinicalReviewReady && CareIntentClassifier.isCareQuestion(q)) {
            var result = base("care", "", id);
            appendCare(result, q, selected);
            return result;
        }
        return base("faq", "Chưa có tài liệu phù hợp đã được duyệt. PetCare hỗ trợ các câu hỏi về dịch vụ chăm sóc. Với vấn đề sức khỏe, hãy liên hệ bác sĩ thú y.", id);
    }

    private void appendCare(Map<String, Object> result, String question, Pet selected) {
        String prefix = String.valueOf(result.get("answer"));
        if (CareIntentClassifier.asksForTreatment(question)) {
            result.put("answer", (prefix.isBlank() ? "" : prefix + " ")
                    + "Thuốc và liều dùng cần bác sĩ thú y quyết định theo từng thú cưng; vui lòng hỏi bác sĩ trước khi sử dụng.");
            result.put("sources", List.of(Map.of("sourceFile", MEDICATION_SOURCE, "header", "FDA Medications for Your Pet")));
            return;
        }
        Map<String, Object> knowledge = existingAi.askPublicCare(question, selected == null ? null : selected.getSpecies());
        Object sourceValue = knowledge.get("sources");
        if (sourceValue instanceof List<?> sources && sources.stream().anyMatch(source ->
                source instanceof Map<?, ?> item && String.valueOf(item.get("sourceFile")).startsWith("https://"))
                && !CareIntentClassifier.containsDose(String.valueOf(knowledge.get("answer")))) {
            result.put("answer", prefix.isBlank() ? knowledge.get("answer") : prefix + "\n\nThông tin chăm sóc chung: " + knowledge.get("answer"));
            result.put("sources", sources);
        } else {
            result.put("answer", prefix.isBlank() ? NO_CARE_SOURCE : prefix + "\n\n" + NO_CARE_SOURCE);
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
