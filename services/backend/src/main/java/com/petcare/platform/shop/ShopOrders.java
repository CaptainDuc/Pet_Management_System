package com.petcare.platform.shop;

import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.common.internal.PayableResponse;
import com.petcare.platform.loyalty.service.LoyaltyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@RequiredArgsConstructor
public class ShopOrders {
    private final JdbcClient db;
    private final LoyaltyService loyalty;

    public record Line(@NotNull UUID variantId, @Min(1) @Max(99) int quantity, @Positive Long expectedPrice) {}
    public record Request(UUID petId, UUID bookingId, @NotEmpty @Size(max=30) List<@Valid @NotNull Line> items) {}
    public record Item(UUID orderId, UUID variantId, String productName, String variantLabel,
                       int quantity, long unitPrice, long subtotal) {}
    public record Order(UUID id, UUID customerId, String customerName, String customerPhone, String petName, UUID petId, UUID bookingId,
                        String pickupCode, String status, long totalAmount, String paymentStatus,
                        BigDecimal receivedAmount, OffsetDateTime createdAt, OffsetDateTime confirmedAt,
                        OffsetDateTime paidAt, String paymentOrderCode, OffsetDateTime completedAt) {}
    public record Detail(Order order, List<Item> items) {}
    private record Price(String name, String label, long price) {}

    private static final String SELECT = """
            select o.*,u.full_name as customer_name,u.phone as customer_phone,p.name as pet_name
            from product_orders o join users u on u.id=o.customer_id left join pets p on p.id=o.pet_id
            """;

    public UUID checkContext(UUID customer, UUID pet, UUID booking) {
        if (booking != null) {
            UUID booked = db.sql("""
                    select pet_id from bookings where id=? and customer_id=?
                    and status not in ('CANCELLED','NO_SHOW','COMPLETED')
                    """).params(booking,customer).query(UUID.class).optional()
                    .orElseThrow(() -> new ResourceNotFoundException("Booking",booking));
            if (pet!=null && !pet.equals(booked)) throw new BusinessException("Bé không khớp với lịch hẹn.");
            pet = booked;
        }
        if (pet!=null && !db.sql("select exists(select 1 from pets where id=? and owner_id=? and is_active)")
                .params(pet,customer).query(Boolean.class).single()) throw new ResourceNotFoundException("Pet",pet);
        return pet;
    }

    @Transactional
    public Order create(UUID customer, Request request) {
        UUID pet = checkContext(customer,request.petId(),request.bookingId());
        var seen = new HashSet<UUID>();
        UUID order = UUID.randomUUID();
        var items = new ArrayList<Item>();
        long total = 0;
        for (Line line : request.items()) {
            if (!seen.add(line.variantId())) throw new BusinessException("Biến thể bị trùng.");
            Price price = db.sql("""
                    select p.name,v.label,v.price from product_variants v join products p on p.id=v.product_id
                    where v.id=? and p.is_active and v.is_active and v.is_available
                    """).param(line.variantId()).query(Price.class).optional()
                    .orElseThrow(() -> new BusinessException("Sản phẩm đã hết hoặc ngừng bán. Vui lòng tải lại giỏ hàng."));
            if (line.expectedPrice()!=null && line.expectedPrice()!=price.price())
                throw new BusinessException("Giá đã thay đổi. Vui lòng tải lại giỏ hàng.");
            long subtotal = price.price()*line.quantity();
            total += subtotal;
            items.add(new Item(order,line.variantId(),price.name(),price.label(),line.quantity(),price.price(),subtotal));
        }
        db.sql("insert into product_orders(id,customer_id,pet_id,booking_id,total_amount) values(?,?,?,?,?)")
                .params(order,customer,pet,request.bookingId(),total).update();
        for (Item i : items) {
            db.sql("""
                    insert into product_order_items(order_id,variant_id,product_name,variant_label,quantity,unit_price,subtotal)
                    values(?,?,?,?,?,?,?)
                    """).params(order,i.variantId(),i.productName(),i.variantLabel(),i.quantity(),i.unitPrice(),i.subtotal()).update();
        }
        return get(order,customer);
    }

    public Order get(UUID id, UUID customer) {
        var order = db.sql(SELECT+" where o.id=?").param(id).query(Order.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Order",id));
        if (customer!=null && !order.customerId().equals(customer)) throw new ResourceNotFoundException("Order",id);
        return order;
    }

    public record Addon(UUID id, UUID bookingId, String pickupCode, String status, String paymentStatus) {}

    public List<Addon> addons() {
        return db.sql("""
                select id,booking_id,pickup_code,status,payment_status from product_orders
                where booking_id is not null and status <> 'CANCELLED' order by created_at desc
                """).query(Addon.class).list();
    }

    public List<Detail> list(UUID customer) {
        var query = db.sql(SELECT+(customer==null ? "" : " where o.customer_id=?")+" order by o.created_at desc");
        if (customer!=null) query.param(customer);
        var orders = query.query(Order.class).list();
        if (orders.isEmpty()) return List.of();
        var items = db.sql("select * from product_order_items where order_id in (:ids) order by product_name")
                .param("ids",orders.stream().map(Order::id).toList()).query(Item.class).list().stream()
                .collect(Collectors.groupingBy(Item::orderId));
        return orders.stream().map(o -> new Detail(o,items.get(o.id()))).toList();
    }

    public PayableResponse payable(UUID id) {
        Order o = get(id,null);
        boolean paid = "PAID".equals(o.paymentStatus());
        if (!paid && !"CONFIRMED".equals(o.status()))
            throw new ResponseStatusException(CONFLICT,"Đơn chưa được xác nhận hoặc đã hủy");
        return new PayableResponse(null,null,"SHOP-"+o.pickupCode(),BigDecimal.valueOf(o.totalAmount()),o.paymentStatus(),paid);
    }

    public Order cancel(UUID id, UUID customer) {
        get(id,customer);
        if (db.sql("""
                update product_orders set status='CANCELLED' where id=? and status in ('PENDING','CONFIRMED') and received_amount=0
                """).param(id).update()!=1) throw new BusinessException("Không thể hủy đơn đã nhận tiền hoặc đã đóng.");
        return get(id,customer);
    }

    @Transactional
    public Order confirm(UUID id, UUID staff) {
        int updated = db.sql("""
                update product_orders set status='CONFIRMED',confirmed_at=now(),confirmed_by=?
                where id=? and status='PENDING' and not exists (
                    select 1 from product_order_items i join product_variants v on v.id=i.variant_id
                    join products p on p.id=v.product_id where i.order_id=product_orders.id
                    and not (v.is_available and v.is_active and p.is_active)
                )
                """).params(staff,id).update();
        if (updated!=1) throw new BusinessException("Đơn đã được xử lý hoặc có sản phẩm ngừng bán, hết hàng.");
        return get(id,null);
    }

    public Order complete(UUID id, UUID staff) {
        if (db.sql("""
                update product_orders set status='COMPLETED',completed_at=now(),completed_by=?
                where id=? and status='READY_FOR_PICKUP' and payment_status='PAID'
                """).params(staff,id).update()!=1) throw new BusinessException("Đơn chưa sẵn sàng hoặc đã nhận.");
        return get(id,null);
    }

    @Transactional
    public void receive(UUID id, String code, BigDecimal amount, BigDecimal received, Instant paidAt) {
        Order order = db.sql(SELECT+" where o.id=? for update of o").param(id).query(Order.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("Unknown product order"));
        if (code==null || code.isBlank() || received==null || received.signum()<=0 || amount==null
                || amount.compareTo(BigDecimal.valueOf(order.totalAmount()))!=0
                || (order.paymentOrderCode()!=null && !order.paymentOrderCode().equals(code)))
            throw new IllegalArgumentException("Invalid product receipt");
        // Both payment.received and payment.completed carry the cumulative balance.
        if (received.compareTo(order.receivedAmount())<=0) return;
        db.sql("update product_orders set payment_order_code=?, received_amount=? where id=?")
                .params(code,received,id).update();
        if ("PAID".equals(order.paymentStatus())) return;
        if (!"CONFIRMED".equals(order.status())) {
            db.sql("update product_orders set status='CANCELLED',payment_status='REFUND_REVIEW' where id=?")
                    .param(id).update();
            return;
        }
        if (received.compareTo(amount)<0) {
            db.sql("update product_orders set payment_status='PARTIALLY_PAID' where id=?").param(id).update();
            return;
        }
        db.sql("update product_orders set status='READY_FOR_PICKUP',payment_status='PAID',paid_at=? where id=?")
                .params(java.sql.Timestamp.from(paidAt==null ? Instant.now() : paidAt),id).update();
        loyalty.getOrCreateAccount(order.customerId());
    }
}
