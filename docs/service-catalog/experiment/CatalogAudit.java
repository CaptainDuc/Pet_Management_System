package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.dto.Recommendation.EngineRequest;
import com.petcare.platform.servicecatalog.domain.CareService;
import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;

// Local stdin/stdout bridge. No Spring application, credentials, database or network.
public class CatalogAudit {
    private static final ObjectMapper JSON = new ObjectMapper();

    static void profiles() throws IOException {
        var result = new LinkedHashMap<String,List<String>>();
        for (String p : List.of("cold","price","time","familiar","balanced","one_short")) {
            var w = Weights.defaults();
            var reasons = switch (p) {
                case "price" -> List.of(LOW_PRICE);
                case "time", "one_short" -> List.of(SHORT_DURATION);
                case "familiar" -> List.of(FAMILIAR_SERVICE);
                default -> List.of(values());
            };
            int n = p.equals("cold") ? 0 : p.equals("one_short") ? 1 : 12;
            for (int i=0; i<n; ++i)
                w = PreferenceCalculator.update(w, reasons, PreferenceCalculator.DEFAULT_ALPHA);
            result.put(p, List.of(w.wPrice().toString(), w.wDuration().toString(), w.wHistory().toString()));
        }
        System.out.println(JSON.writeValueAsString(result));
    }

    static void inspect(String line) throws Exception {
        var catalog = new ArrayList<CareService>();
        for (var row : JSON.readTree(line)) {
            var s = new CareService();
            s.setId(UUID.fromString(row.get("id").asText()));
            s.setName(row.get("name").asText());
            s.setBasePrice(row.get("base_price").decimalValue());
            s.setDurationMinutes(row.get("duration_minutes").asInt());
            s.setActive(row.get("is_active").asBoolean());
            s.setRequiresVeterinarian(row.get("requires_veterinarian").asBoolean());
            for (var id : row.get("components")) s.getIncludedServiceIds().add(UUID.fromString(id.asText()));
            if (RecommendationService.bookable(s)) catalog.add(s);
        }
        catalog.sort(Comparator.comparing(CareService::getId));
        var services = catalog.stream().map(s -> {
            var coverage = s.coveredServiceIds();
            coverage.addAll(CareService.expandCoverage(Set.of(s.getId())));
            coverage.remove(s.getId());
            return Map.of("id",s.getId(),"name",s.getName(),"price",s.getBasePrice(),
                "durationMinutes",s.getDurationMinutes(),"includedServiceIds",new TreeSet<>(s.getIncludedServiceIds()),
                "coveredServiceIds",new TreeSet<>(coverage));
        }).toList();
        var probes = new TreeMap<String,Object>();
        for (String alias : List.of("tắm","tắm nhanh","tắm dưỡng lông","Fresh Care","vệ sinh tai","cắt móng",
                "chăm sóc bàn chân","tắm và cắt móng","combo tắm, tai và móng","tỉa lông khuôn mặt")) {
            var m = BookingChatSelection.mentions(alias,catalog);
            probes.put(alias,Map.of("matched",m.services().stream().map(CareService::getName).toList(),
                "clarify",m.clarify(),"choices",m.alternatives().size()));
        }
        System.out.println(JSON.writeValueAsString(Map.of("catalog",services,"chat",probes)));
    }

    static void check(BufferedReader in) throws Exception {
        int count=0;
        for (String line; (line=in.readLine())!=null;) {
            var r=JSON.readTree(line);
            var request=JSON.treeToValue(r.get(0),EngineRequest.class);
            var w=request.weights();
            var weights=w==null ? Weights.defaults() : new Weights(new java.math.BigDecimal(w.price()),
                new java.math.BigDecimal(w.duration()),new java.math.BigDecimal(w.history()));
            var response=RecommendationClient.decode(request,r.get(1).asText().getBytes(UTF_8));
            RecommendationValidator.validate(request,weights,response);
            ++count;
        }
        System.out.println(count);
    }

    public static void main(String[] args) throws Exception {
        System.setOut(new PrintStream(System.out,true,UTF_8));
        var in=new BufferedReader(new InputStreamReader(System.in,UTF_8));
        switch (args[0]) {
            case "profiles" -> profiles();
            case "inspect" -> { for(String line; (line=in.readLine())!=null;) inspect(line); }
            case "check" -> check(in);
            default -> throw new IllegalArgumentException();
        }
    }
}
