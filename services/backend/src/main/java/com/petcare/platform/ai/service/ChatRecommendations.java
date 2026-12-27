package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationTracking.Source;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.shop.ShopCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.petcare.platform.ai.service.BookingChatLanguage.*;

/** Keep explicit shopping and budget requests usable even without a language model. */
@Service
@RequiredArgsConstructor
class ChatRecommendations {
    private final RecommendationService services;
    private final ProductRecommendationService products;
    private final ShopCatalog shop;

    record Reply(String text, List<Choice> choices) {
        Reply(String text) { this(text, List.of()); }
    }

    private static final Pattern MONEY = Pattern.compile(
            "(?<![\\d.,])([0-9]{1,3}(?:[., ][0-9]{3})+|[0-9]+(?:[.,][0-9]{1,2})?)\\s*(trieu|tr|k|nghin|ngan|vnd|d|₫)?(?![a-z0-9]|[.,]\\d)");
    private static final Pattern MINUTES = Pattern.compile("\\b(\\d{1,5})\\s*(phut|min)\\b");
    private static final Pattern HOURS = Pattern.compile("\\b(\\d{1,2})\\s*(tieng|gio|h)\\b");
    private static final Map<Criterion, Pattern> PRIORITIES = Map.of(
            Criterion.LOW_PRICE, Pattern.compile("\\b(re|gia thap|tiet kiem (?:tien|chi phi)|it ton tien)\\b"),
            Criterion.SHORT_DURATION, Pattern.compile("\\b(nhanh|thoi (?:gian|luong) ngan|it thoi gian|tiet kiem thoi gian)\\b"),
            Criterion.FAMILIAR_SERVICE, Pattern.compile("\\b(dich vu quen(?: thuoc)?|(?:da |tung |da tung )(?:su dung|dung|lam)|nhu lan truoc)\\b"));

    // A constraint, a past turn or a model's guess is not a preference.
    static Criterion priority(String text) {
        String question = fold(text).replaceFirst("[?!.]+$", "");
        if (question.matches("(co )?(goi|phuong an) nao (tiet kiem|re|nhanh) hon( khong)?"))
            return question.contains("nhanh") ? Criterion.SHORT_DURATION : Criterion.LOW_PRICE;
        var found = EnumSet.noneOf(Criterion.class);
        for (var clause : question.replaceAll("\\btam (?:say )?nhanh\\b", "tam").split("[,.;!?]|\\b(?:nhung|thay vao do)\\b")) {
            if (clause.matches(".*\\b(khong|dung (?:chon|uu tien|tim|lay)|chang|thoi khoi|bo qua|chua)\\b.*")
                    || clause.matches(".*\\b(lich su|xem lai|tra cuu|da tung (?:dung|su dung) (?:dich vu )?(?:gi|nao))\\b.*")
                    || !clause.matches(".*\\b(uu tien|muon|thich|can|chon|nhanh nhat|re nhat|thap nhat|ngan nhat)\\b.*"))
                continue;
            PRIORITIES.forEach((key, pattern) -> { if (pattern.matcher(clause).find()) found.add(key); });
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    static boolean productIntent(String text) {
        return !productTerms(text).isEmpty() || fold(text).matches(
                ".*\\b(san pham|mua kem|mua them|thuc an|do an|thuc pham|snack|quan ao|trang phuc|do ve sinh)\\b.*")
                || text.matches("(?siuU).*\\bmua\\b.*");
    }
    private static final Map<String, Pattern> PRODUCT_TYPES = Map.of(
            "FOOD", Pattern.compile("\\b(hat|pate|banh thuong|sup thuong)\\b"),
            "CARE", Pattern.compile("\\b(sua tam|dau goi|khan tam|khan lau|khan uot|luoc|gang tay|ban chai rang|tui ve sinh)\\b"),
            "CLOTHING", Pattern.compile("\\b(ao mua|ao khoac|ao len|ao thun|ao polo|ao dai|hoodie|do ngu)\\b"));

    static Map<String, Set<String>> productTerms(String text) {
        var terms = new HashMap<String, Set<String>>();
        var q = fold(text);
        PRODUCT_TYPES.forEach((category, pattern) -> pattern.matcher(q).results().forEach(match ->
                terms.computeIfAbsent(category, key -> new HashSet<>()).add(match.group())));
        if (text.toLowerCase(Locale.ROOT).matches("(?sU).*\\bváy\\b.*"))
            terms.computeIfAbsent("CLOTHING", key -> new HashSet<>()).add("vay");
        return terms;
    }

    static Long budget(String text) {
        String normalized = fold(text)
                .replaceAll("\\b\\d{4}-\\d{1,2}-\\d{1,2}\\b|\\b\\d{1,2}/\\d{1,2}/\\d{4}\\b", " ")
                .replaceAll("\\b\\d+(?:[.,]\\d+)?\\s*(kg|ky|ki|gam|g|ml|phut|min|gio|tieng|tuoi)\\b", " ");
        var match = MONEY.matcher(normalized);
        while (match.find()) {
            if (match.start() > 0 && normalized.charAt(match.start() - 1) == '-') return -1L;
            String raw = match.group(1);
            String unit = Objects.toString(match.group(2), "");
            if (unit.isEmpty() && raw.length() < 4 && !normalized.equals(raw)) continue;
            if (raw.matches("\\d{1,3}(?:[., ]\\d{3})+")) raw = raw.replaceAll("[., ]", "");
            int factor = switch (unit) {
                case "trieu", "tr" -> 1_000_000;
                case "k", "nghin", "ngan" -> 1_000;
                default -> 1;
            };
            if (raw.length() > 12 || factor == 1 && raw.matches(".*[.,].*")) return -1L;
            return new BigDecimal(raw.replace(',', '.')).multiply(BigDecimal.valueOf(factor)).longValueExact();
        }
        return null;
    }

    static boolean needsReasoning(String text) {
        String q = fold(text);
        return q.matches(".*\\b(di ung|ken an|khong an|khong thich|tranh|khong chua|tinh giup|so sanh|vi sao|giai thich|"
                + "uu tien|phu hop hon|phuong an nao|hop ly|cuoi tuan|tuan sau|co ban|shop ban|con ban|"
                + "co nen mua|co gi khac|khac nhau)\\b.*")
                || (!productTerms(text).isEmpty() && (q.matches(".*\\b(gia|bao nhieu|co khong|shop|cua hang)\\b.*")
                    || text.matches("(?siuU).*\\bbán\\b.*")))
                || q.matches(".*\\b(mua|goi y|tim|chon|gia)\\b.*\\b(dat lich|tim gio|ngay mai|thu bay|chu nhat|con gio)\\b.*")
                || q.split(" ").length > 22;
    }

    static Long statedBudget(String text) {
        Long numeric = budget(text);
        if (numeric != null) return numeric;
        var words = Pattern.compile("\\b(mot|hai|ba|bon|nam|sau|bay|tam|chin) (tram (?:nghin|ngan)|trieu)\\b")
                .matcher(fold(text));
        if (!words.find()) return null;
        int value = List.of("khong","mot","hai","ba","bon","nam","sau","bay","tam","chin").indexOf(words.group(1));
        return value * (words.group(2).equals("trieu") ? 1_000_000L : 100_000L);
    }

    // Recover explicit requirements the model omitted. An unspecified spa is only a suggestion.
    static Advice shoppingRequest(String text, List<CareService> catalog) {
        return shoppingRequest(text, catalog, null);
    }

    static Advice shoppingRequest(String text, List<CareService> catalog, Advice previous) {
        var request = parse(text, previous, () -> catalog);
        if (request == null || !request.products()) return null;
        if (request.needs().isEmpty() && names(text,"spa") && !fold(text).matches(".*\\b(khong|bo|thoi) (di )?spa\\b.*")) {
            var basic = catalog.stream().filter(c -> c.getIncludedServiceIds().isEmpty() && fold(c.getName()).equals("tam ve sinh"))
                    .findFirst();
            if (basic.isPresent()) return new Advice(true, true, List.of(basic.get().getId()), request.categories(),
                    request.budget(), request.minutes(), request.productTerms());
        }
        return request;
    }

    record Listing(String name, String variant, String species, long priceVnd) {}

    static String listingText(List<Listing> items) {
        if (items.isEmpty()) return "Mình chưa tìm thấy sản phẩm khớp tên này. Bạn cho mình thêm tên hoặc loại sản phẩm nhé.";
        return items.stream().map(i -> i.name() + " (" + i.variant() + ") · " + money(i.priceVnd()))
                .collect(Collectors.joining("\n"));
    }

    static Set<Long> prices(String text) {
        var result = new HashSet<Long>();
        var match = MONEY.matcher(fold(text.replace('\u202f',' ').replace('\u00a0',' ')));
        while (match.find()) {
            if (match.group(2) == null && match.group(1).length() < 5) continue;
            var amount = budget(match.group().strip());
            if (amount != null) result.add(amount);
        }
        return result;
    }

    static boolean supportedPrices(String text, List<Listing> items, List<Choice> choices, Long limit) {
        var amounts = prices(text);
        if (amounts.isEmpty()) return true;
        var known = new HashSet<Long>();
        if (limit != null) known.add(limit);
        for (var item : items) known.add(item.priceVnd());
        for (var choice : choices) {
            known.addAll(prices(choice.detail()));
            if (choice.productTotal() != null) known.add(choice.productTotal());
        }
        return known.containsAll(amounts);
    }

    List<Listing> search(String keyword) {
        var catalog = shop.read(false);
        String q = fold(keyword).replaceAll("[^a-z0-9 ]", " ").strip();
        String species = q.matches(".*\\bmeo\\b.*") ? "CAT" : q.matches(".*\\bcho$|^cho\\b.*") ? "DOG" : null;
        var tokens = Arrays.stream(q.split(" +")).filter(t -> !Set.of("cho","meo","be","danh","loai","").contains(t)).toList();
        if (tokens.isEmpty() && species == null) return List.of();
        var categories = catalog.categories().stream().collect(Collectors.toMap(ShopCatalog.Category::id, ShopCatalog.Category::name));
        var items = catalog.products().stream().filter(p -> species == null || "BOTH".equals(p.species()) || species.equals(p.species()))
                .collect(Collectors.toMap(ShopCatalog.Product::id, p -> p));
        return catalog.variants().stream().filter(v -> items.containsKey(v.productId())).map(v -> {
            var p = items.get(v.productId());
            var label = p.name() + " " + v.label() + " " + categories.get(p.categoryId());
            return tokens.stream().allMatch(t -> names(label,t)) ? new Listing(p.name(), v.label(), p.species(), v.price()) : null;
        }).filter(Objects::nonNull).limit(10).toList();
    }

    // Extract constraints only from the customer's words. Never write them to the owned pet.
    private static final Pattern AVOID = Pattern.compile(
            "\\b(?:di ung(?: voi)?|tranh|khong (?:an|thich|chua))\\s+([^.!?;\\n]{1,80})");

    void rememberPreferences(State state, String text) {
        if (state.petId == null) return;
        var q = fold(text);
        if (q.contains("ken an")) {
            if (q.contains("khong ken an")) state.pickyEaters.remove(state.petId);
            else state.pickyEaters.add(state.petId);
        }
        var matches = AVOID.matcher(q.replaceAll("\\b(khong (con |bi )?|het )di ung\\b", " "));
        if (!matches.find()) return;
        var tags = shop.read(false).products().stream().flatMap(p -> ProductRecommendationService.tags(p.allergenTags()).stream())
                .distinct().toList();
        do {
            String clause = matches.group(1).split("\\b(nhung|toi|minh|muon|ngan sach|goi y|mua|thay bang)\\b",2)[0];
            for (var tag : tags) if (names(clause, tag))
                state.avoidByPet.computeIfAbsent(state.petId, key -> new LinkedHashSet<>()).add(tag);
        } while (matches.find());
    }

    static void rememberAdvice(State state, Advice query, List<Choice> choices) {
        if (state.petId == null) return;
        var options = choices.stream().filter(c -> Set.of("PLAN","PRODUCT").contains(c.action()))
                .limit(3).map(c -> c.label() + " · " + c.detail()).toList();
        state.adviceByPet.put(state.petId, new AdviceMemory(query, options));
    }

    static Advice parse(String text, Advice previous, java.util.function.Supplier<List<CareService>> catalog) {
        // Keep “tầm 300k” distinct from “tắm” before stripping accents.
        String q = fold(text.replaceAll("(?iu)\\btầm\\b","khoảng")).replace("ve sinh & cham soc","ve sinh va cham soc")
                .replace("tui tien", "ngan sach");
        if (q.matches(".*\\b(dat lich|huy|khong mua|dung lai|thoi(?! gian| luong)|gia bao nhieu|lich su)\\b.*")
                && !q.contains("goi y")) return null;
        if (CareIntentClassifier.asksRoutineAdvice(text)) return null;
        var terms = productTerms(text);
        var categories = new LinkedHashSet<>(terms.keySet());
        if (q.matches(".*\\b(thuc an|do an|thuc pham|snack)\\b.*")) categories.add("FOOD");
        if (q.matches(".*\\b(ao|trang phuc)\\b.*")) categories.add("CLOTHING");
        if (q.matches(".*\\b(ve sinh va cham soc|do ve sinh|san pham (ve sinh|cham soc))\\b.*"))
            categories.add("CARE");
        boolean prioritize = priority(text) != null;
        boolean explicit = q.matches(".*\\b(goi y|tu van|de xuat|ngan sach|ket hop)\\b.*") || prioritize;
        boolean shopping = !categories.isEmpty() || q.matches(".*\\b(san pham|mua kem|mua gi)\\b.*");
        Long amount = budget(text);
        var duration = MINUTES.matcher(q);
        Integer minutes = duration.find() ? Integer.valueOf(duration.group(1)) : null;
        var hours = HOURS.matcher(q);
        if (hours.find() && (hours.group(2).equals("tieng")
                || q.substring(0, hours.start()).strip().matches(".*\\b(toi da|trong vong|khong qua|thoi luong)")))
            minutes = Integer.parseInt(hours.group(1)) * 60 + (minutes == null ? 0 : minutes);
        boolean add = previous != null && q.matches(".*\\b(them|kem)\\b.*");
        // Accent folding alone cannot distinguish “bán” from “bạn” or “ban đầu”.
        boolean buying = q.matches(".*\\b(mua|tim|chon|co ban|shop ban|toi can|minh can)\\b.*")
                || text.matches("(?siuU).*\\bbán\\b.*");
        if (shopping && !buying && !explicit && amount == null &&
                q.matches(".*\\b(co nen|lam sao|tai sao|nen lam gi|can giu|sau khi mo|da mo|co can|duoc khong)\\b.*"))
            return null;
        if (!explicit && amount == null && previous == null && !(shopping && buying)) return null;

        var mentions = BookingChatSelection.mentions(q.replaceAll("\\b(sua tam|khan tam|(luoc|gang tay) chai long)\\b", " "), catalog.get());
        var needs = new LinkedHashSet<UUID>();
        for (var service : mentions.services()) {
            if (service.getIncludedServiceIds().isEmpty()) needs.add(service.getId());
            else needs.addAll(service.performedComponents());
        }
        boolean service = !needs.isEmpty() || names(q,"dich vu");
        // Leave open-ended requests with a budget in words to the existing agent.
        if (amount == null && (service || previous != null && previous.services())) amount = statedBudget(text);
        if (service && productIntent(text) && !q.contains("khong mua")) shopping = true;
        boolean generic = q.contains("ngan sach") || (amount != null && q.matches(".*\\b(goi y|tu van|de xuat)\\b.*") && !service && !shopping);
        boolean follow = previous != null && (prioritize || amount != null || minutes != null || shopping || service
                || q.matches(".*\\b(doi be|goi y khac|goi y lai|re hon|khong gioi han)\\b.*"));
        if (!shopping && !service && !generic && !follow) return null;
        if (!follow && !prioritize && amount == null && !shopping && !generic && !names(q, "goi y") && !names(q,"de xuat")) return null;
        boolean newTopic = !add && ((explicit && (service || shopping) && !q.startsWith("ngan sach")
                && !(prioritize && needs.isEmpty() && !shopping))
                || shopping && q.matches(".*\\b(tim|mua|doi sang)\\b.*"))
                || q.equals("goi y theo ngan sach");
        boolean only = (shopping || service) && q.matches(".*\\b(chi|rieng)\\b.*");
        if (follow && !newTopic && !only) {
            service |= previous.services();
            shopping |= previous.products();
            if (add) {
                categories.addAll(previous.categories());
                previous.productTerms().forEach((code, filters) ->
                        terms.computeIfAbsent(code, key -> new HashSet<>()).addAll(filters));
            } else if (categories.isEmpty()) {
                categories.addAll(previous.categories());
                terms.putAll(previous.productTerms());
            }
            if (needs.isEmpty() || add) needs.addAll(previous.needs());
            if (amount == null && !q.contains("khong gioi han")) amount = previous.budget();
            if (minutes == null) minutes = previous.minutes();
        }
        return new Advice(service, shopping, List.copyOf(needs), categories, amount, minutes, terms,
                follow && !newTopic && !only ? previous.selection() : Recommendation.Selection.DEFAULT,
                follow && !newTopic && !only ? previous.window() : null, null);
    }

    Reply suggest(ChatRecommendationWorkflow.Turn turn, Source source, List<Pet> owned, State state,
                  Advice query, List<String> tools, String confirmedSpecies) {
        state.advice = query;
        state.recommendations = null;
        if (query.services() && state.bookingId == null) {
            state.serviceIds.clear();
            state.budget = null;
            state.maxDurationMinutes = null;
        }
        if (state.petId == null)
            return new Reply("Bạn muốn mình gợi ý cho bé nào?", owned.stream()
                    .map(p -> new Choice(p.getId(),p.getName(),p.getSpecies(),"PET")).toList());
        if (!query.services() && !query.products())
            return new Reply("Bạn cần dịch vụ, sản phẩm hay cả hai? Cho mình biết nhu cầu và số tiền dự kiến, ví dụ “tắm và mua áo với 400k”.");
        if (query.services() && state.bookingId != null)
            return new Reply("Bạn đã đặt lịch trong cuộc trò chuyện này. Hãy mở cuộc trò chuyện mới để so sánh dịch vụ cho lịch khác.");
        if (query.services() && query.needs().isEmpty()) {
            String options = services.needs().stream().map(Recommendation.Item::name).collect(Collectors.joining(", "));
            return new Reply("Bạn cần dịch vụ nào cho bé? " + options + ".\n"
                    + (query.products() ? "Ví dụ “Tắm và mua thức ăn, tổng 500k”." : "Bạn có thể kèm ngân sách và thời gian, ví dụ “Tắm và cắt móng, 300k, 90 phút”."));
        }
        if (query.needs().size() > 6) return new Reply("Mỗi lần mình so sánh được tối đa 6 nhu cầu. Bạn chọn ít hơn nhé.");
        if (query.minutes() != null && (query.minutes() < 15 || query.minutes() > 210))
            return new Reply("Bạn chọn thời lượng từ 15 đến 210 phút nhé.");
        if (query.products() && query.budget() == null)
            return new Reply("Bạn muốn chi tối đa bao nhiêu cho " + (query.services() ? "cả dịch vụ và sản phẩm" : "sản phẩm")
                    + "? Bạn có thể nhắn “300k” hoặc “300.000 đ”.");
        if (query.budget() != null && (query.budget() < (query.products() ? 1 : 0) || query.budget() > 1_000_000_000))
            return new Reply("Bạn kiểm tra lại số tiền giúp mình nhé. Ngân sách tối đa là 1.000.000.000 đ.");
        Pet pet = owned.stream().filter(p -> p.getId().equals(state.petId)).findFirst().orElseThrow();
        String species = ChatPetProfile.speciesCode(pet.getSpecies());
        if (species == null) species = confirmedSpecies;
        if (query.products() && species == null) {
            state.awaiting = "ADVICE_SPECIES";
            return new Reply("Hồ sơ chưa ghi rõ loài. " + pet.getName() + " là chó hay mèo? "
                    + "Mình chỉ dùng câu trả lời cho lần gợi ý này và giữ nguyên hồ sơ.");
        }
        try {
            if (query.services()) {
                var budget = query.budget() == null ? null : BigDecimal.valueOf(query.budget());
                tools.add("recommend_services");
                var result = turn.recommend(source, state.petId, query.needs(), budget, query.minutes(), query.products(), query.selection(), query.priority());
                state.recommendations = result;
                state.budget = budget;
                state.maxDurationMinutes = query.minutes();
                if (!query.products() || result.recommendations().isEmpty())
                    return new Reply(serviceMessage(result, query.selection()), serviceChoices(result));
            }
            tools.add("recommend_products");
            return withProducts(turn.customer, state, query, pet, species);
        } catch (BusinessException ex) {
            return new Reply(ex.getMessage());
        }
    }

    private static String serviceMessage(Recommendation.Response result, Recommendation.Selection selection) {
        String prefix = switch (selection.scope()) {
            case ALL -> "";
            case EXACT -> "Chỉ gồm các dịch vụ bạn yêu cầu. ";
            case SINGLES -> "Chỉ so sánh dịch vụ đặt lẻ. ";
        };
        if (!selection.excludedServiceIds().isEmpty()) prefix += "Đã bỏ các dịch vụ bạn loại trừ. ";
        String answer = prefix + result.message();
        if (selection.scope() != Recommendation.Scope.ALL && result.recommendations().isEmpty())
            return answer + " Để so sánh thêm, bạn có thể nhắn “Gợi ý lại, xem cả combo”.";
        if (selection.scope() != Recommendation.Scope.SINGLES && !result.recommendations().isEmpty()
                && result.baselineDurationMinutes() <= result.maxDurationMinutes()
                && (result.budget() == null || result.baselinePrice().compareTo(result.budget()) <= 0)) {
            answer += "\nĐặt lẻ đúng nhu cầu · " + money(result.baselinePrice().longValueExact()) + " · "
                    + result.baselineDurationMinutes() + " phút.";
        }
        return answer;
    }

    private Reply withProducts(UUID user, State state, Advice query, Pet pet, String species) {
        var catalog = shop.read(false);
        var categories = catalog.categories().stream().filter(c -> query.categories().contains(c.code()))
                .map(ShopCatalog.Category::id).collect(Collectors.toSet());
        if (categories.size() != query.categories().size()) return new Reply("Danh mục vừa thay đổi. Bạn chọn lại nhóm sản phẩm nhé.");
        if (query.categories().equals(Set.of("CLOTHING"))) {
            var weight = pet.getWeight();
            if (weight == null || weight.signum() <= 0)
                return new Reply("Bạn cập nhật cân nặng của " + pet.getName() + " để mình chọn đúng size nhé.",serviceChoices(state.recommendations));
            var clothes = categories.iterator().next();
            var shirts = catalog.products().stream().filter(p -> clothes.equals(p.categoryId()))
                    .filter(p -> "BOTH".equals(p.species()) || species.equals(p.species()))
                    .map(ShopCatalog.Product::id).collect(Collectors.toSet());
            if (catalog.variants().stream().noneMatch(v -> shirts.contains(v.productId()) && v.active()
                    && v.minWeightKg() != null && v.maxWeightKg() != null && weight.compareTo(v.minWeightKg()) >= 0
                    && weight.compareTo(v.maxWeightKg()) <= 0))
                return new Reply("Hiện chưa có size phù hợp với " + pet.getName() + " (" + ChatProfileUpdate.weight(weight)
                        + "). Bạn có thể chọn nhóm sản phẩm khác.",serviceChoices(state.recommendations));
        }
        var codes = catalog.categories().stream().collect(Collectors.toMap(ShopCatalog.Category::id, ShopCatalog.Category::code));
        var names = catalog.products().stream().filter(p -> {
            var terms = query.productTerms().get(codes.get(p.categoryId()));
            return terms == null || terms.stream().anyMatch(term -> names(p.name(), term));
        }).collect(Collectors.toMap(ShopCatalog.Product::id, ShopCatalog.Product::name));
        var variants = catalog.variants().stream().collect(Collectors.toMap(ShopCatalog.Variant::id, v -> v));
        var matching = catalog.variants().stream().filter(v -> names.containsKey(v.productId()))
                .map(ShopCatalog.Variant::id).collect(Collectors.toSet());
        List<Choice> choices = new ArrayList<>();
        // Rank within each service option's remaining budget, never charge the service a second time.
        var options = query.services() ? state.recommendations.recommendations() : Collections.<Recommendation.Option>singletonList(null);
        String message = "Ngân sách chỉ đủ cho dịch vụ. Bạn có thể tăng ngân sách hoặc bớt nhu cầu.";
        for (var service : options) {
            long servicePrice = service == null ? 0 : service.totalPrice().longValueExact();
            long remaining = query.budget() - servicePrice;
            if (remaining <= 0) continue;
            var context = service == null ? Map.<UUID,String>of() : service.items().stream()
                    .collect(Collectors.toMap(Recommendation.Item::id, Recommendation.Item::name));
            var result = products.recommend(user, new ProductRecommendationService.Request(state.petId, remaining, categories, null),
                    context, matching, species, state.avoidByPet.getOrDefault(state.petId, Set.of()));
            message = result.message();
            var plans = new ArrayList<>(result.recommendations());
            boolean trial = state.pickyEaters.contains(state.petId) && query.categories().contains("FOOD");
            if (trial) plans.sort(Comparator.comparingInt((ProductRecommendationService.Plan p) -> p.variantIds().size())
                    .reversed().thenComparingLong(ProductRecommendationService.Plan::totalPrice));
            for (var plan : plans) {
                var items = plan.variantIds().stream().map(variants::get).toList();
                if (items.stream().anyMatch(Objects::isNull) || items.stream().mapToLong(ShopCatalog.Variant::price).sum() != plan.totalPrice())
                    throw new BusinessException("Sản phẩm vừa thay đổi. Bạn yêu cầu gợi ý lại nhé.");
                var label = items.stream().map(v -> names.get(v.productId()) + " (" + v.label() + ")").collect(Collectors.joining(" + "));
                String detail = items.stream().map(v -> names.get(v.productId()) + " · " + money(v.price())).collect(Collectors.joining("\n"));
                if (service != null) {
                    label = serviceName(service) + " + " + label;
                    detail = serviceName(service) + " · " + money(servicePrice) + " · " + service.durationMinutes() + " phút\n" + detail;
                }
                detail += "\nTổng " + money(servicePrice + plan.totalPrice()) + "\n" + String.join(" ", plan.reasons());
                if (trial && plan == plans.getFirst()) detail += "\nƯu tiên phương án ít tốn tiền để bé kén ăn có thể thử trước.";
                choices.add(service == null
                        ? new Choice(planId(plan.variantIds()), label, detail, "PRODUCT", false, false, plan.variantIds(), plan.totalPrice())
                        : plan(state.recommendations, service, label, detail, plan.variantIds(), plan.totalPrice()));
                if (service != null) break; // One bookable card per distinct service plan.
            }
        }
        if (choices.isEmpty() && query.services()) return new Reply(message + " Bạn vẫn có thể đặt riêng dịch vụ.", serviceChoices(state.recommendations));
        if (query.services()) {
            choices.sort(Comparator.comparingInt((Choice c) -> c.variantIds().size()).reversed());
            message = "Các phương án trong " + money(query.budget()) + ". Sản phẩm và dịch vụ thanh toán riêng. Bạn có thể thêm sản phẩm vào giỏ trước khi đặt lịch.";
        }
        if (query.services() && !choices.isEmpty() && categories.size() > 1 && choices.stream().noneMatch(c -> c.variantIds().size() == categories.size()))
            message += " Chưa có phương án đủ tất cả nhóm bạn chọn. Mình chỉ liệt kê những món phù hợp.";
        return new Reply(message, choices);
    }

    static List<Choice> serviceChoices(Recommendation.Response result) {
        if (result == null) return List.of();
        return result.recommendations().stream().map(o -> plan(result, o, serviceName(o),
                money(o.totalPrice().longValueExact()) + " · " + o.durationMinutes() + " phút\n" + String.join(" ",o.reasons()), List.of(), null)).toList();
    }
    private static Choice plan(Recommendation.Response result, Recommendation.Option option, String label,
                               String detail, List<UUID> variants, Long productTotal) {
        return new Choice(planId(option.serviceIds()), label, detail, "PLAN", false, false, variants, productTotal,
                result.recommendationId(), option.optionId(), result.modelVersion(), null, null, false);
    }
    private static String serviceName(Recommendation.Option option) {
        return option.items().stream().map(Recommendation.Item::name).collect(Collectors.joining(" + "));
    }
    private static String money(long amount) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " ₫";
    }
    static UUID planId(List<UUID> ids) {
        return UUID.nameUUIDFromBytes(ids.stream().sorted().map(UUID::toString).collect(Collectors.joining(",")).getBytes(StandardCharsets.UTF_8));
    }
}
