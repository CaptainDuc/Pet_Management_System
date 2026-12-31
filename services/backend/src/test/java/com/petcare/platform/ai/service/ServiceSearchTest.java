package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceSearchTest {
    private CareService item(String name) {
        var s = new CareService();
        s.setId(UUID.randomUUID());
        s.setName(name);
        s.setDescription("Chăm sóc cho bé");
        s.setBasePrice(BigDecimal.TEN);
        s.setDurationMinutes(30);
        return s;
    }

    @Test void livePriceAndDurationButNoStaleTextOrRemovedServices() {
        var s = item("Spa dưỡng lông");
        var catalog = Map.of(s.getId(), s);
        var hash = ServiceSearch.hash(ServiceSearch.documents(catalog).get(s.getId()));
        var hits = List.of(new ServiceSearch.Hit(s.getId(), hash, .85));
        s.setBasePrice(BigDecimal.valueOf(150000));
        s.setDurationMinutes(45);
        var result = ServiceSearch.validated(hits, catalog, .6);
        assertThat(result.getFirst().price()).isEqualTo(s.getBasePrice());
        assertThat(result.getFirst().durationMinutes()).isEqualTo(45);
        assertThat(result.getFirst().needs()).containsExactly(s.getId());
        assertThat(ServiceSearch.validated(hits, Map.of(), .6)).isEmpty();
        assertThat(ServiceSearch.validated(hits, catalog, .9)).isEmpty();
        s.setDescription("Dịch vụ đã thay đổi");
        assertThat(ServiceSearch.validated(hits, catalog, .6)).isEmpty();
    }

    @Test void alternativesAreNotMandatoryAndComponentRenameInvalidatesCombo() {
        var step = item("Làm sạch lông");
        var combo = item("Combo");
        combo.getIncludedServiceIds().add(step.getId());
        var catalog = Map.of(step.getId(), step, combo.getId(), combo);
        var docs = ServiceSearch.documents(catalog);
        var hits = List.of(new ServiceSearch.Hit(combo.getId(), ServiceSearch.hash(docs.get(combo.getId())), .8),
                new ServiceSearch.Hit(step.getId(), ServiceSearch.hash(docs.get(step.getId())), .79));
        var results = ServiceSearch.validated(hits, catalog, .6);
        assertThat(results.getFirst().needs()).containsExactly(step.getId());
        assertThat(ServiceSearch.confident(results)).isFalse();
        step.setName("Tắm dưỡng");
        assertThat(ServiceSearch.validated(hits, catalog, .6)).isEmpty();
        assertThat(ServiceSearch.documents(Map.of(combo.getId(), combo))).isEmpty();
    }
}
