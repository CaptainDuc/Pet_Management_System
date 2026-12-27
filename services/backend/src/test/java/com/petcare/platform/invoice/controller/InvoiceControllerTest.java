package com.petcare.platform.invoice.controller;

import com.petcare.platform.common.security.UserPrincipal;
import com.petcare.platform.invoice.dto.IssueInvoiceRequest;
import com.petcare.platform.invoice.service.InvoiceService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.*;

class InvoiceControllerTest {
    @Test
    void normalizesBeforeValidatingAndPreservesAnAbsentHeader() {
        var invoices = mock(InvoiceService.class);
        var controller = new InvoiceController(invoices);
        var request = new IssueInvoiceRequest(UUID.randomUUID());
        var user = UserPrincipal.builder().id(UUID.randomUUID()).build();
        var key = "x".repeat(128);
        controller.issue(request, user, " " + key + "\t");
        controller.issue(request, user, key);
        controller.issue(request, user, null);
        verify(invoices, times(2)).issue(request.bookingId(), user.getId(), key);
        verify(invoices).issue(request.bookingId(), user.getId(), null);
        for (String invalid : new String[]{"  ", key + "x"}) {
            assertThatExceptionOfType(ResponseStatusException.class)
                    .isThrownBy(() -> controller.issue(request, user, invalid))
                    .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verifyNoMoreInteractions(invoices);
    }
}
