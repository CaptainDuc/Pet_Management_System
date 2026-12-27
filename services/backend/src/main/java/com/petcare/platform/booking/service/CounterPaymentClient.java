package com.petcare.platform.booking.service;

import com.petcare.platform.common.exception.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Component
public class CounterPaymentClient {
    private final RestClient client;

    public CounterPaymentClient(@Value("${app.payment.base-url}") String url,
                                @Value("${app.internal.api-key}") String key) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(3000);
        client = RestClient.builder().baseUrl(url).requestFactory(factory).defaultHeader("X-Internal-Key", key).build();
    }

    private record CashCheck(String status) {}

    /** Called only while holding the booking row lock. Only an explicit approval permits cash. */
    public void requireAvailable(UUID bookingId, UUID invoiceId) {
        CashCheck check;
        try {
            check = client.post().uri(uri -> {
                uri.path("/internal/bookings/{id}/check-cash");
                if (invoiceId != null) uri.queryParam("invoiceId", invoiceId);
                return uri.build(bookingId);
            }).retrieve().body(CashCheck.class);
        } catch (RestClientException ex) {
            throw unavailable();
        }
        if (check == null || check.status() == null) throw unavailable();
        switch (check.status()) {
            case "AVAILABLE" -> { }
            case "PENDING" -> throw new ConflictException("Mã VietQR còn hiệu lực. Vui lòng chờ mã hết hạn và kiểm tra lại trước khi thu tiền mặt.");
            case "RECEIVED" -> throw new ConflictException("Đã có giao dịch chuyển khoản. Không thu thêm tiền mặt.");
            case "BUSY" -> throw new ConflictException("Đang xử lý thanh toán trực tuyến. Chưa thu tiền mặt, vui lòng kiểm tra lại.");
            default -> throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Chưa kiểm tra được chuyển khoản. Tạm dừng thu tiền mặt và thử lại sau.");
    }
}
