package com.petcare.platform.shop;

import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.SecurityUtils;
import com.petcare.platform.shop.ShopCatalog.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

import static com.petcare.platform.common.security.SecurityUtils.requireCurrentUserId;

@RestController
@RequestMapping("/api/v1/shop")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('CUSTOMER','STAFF','OWNER')")
public class ShopController {
    private static final String MANAGE = "hasAnyRole('STAFF','OWNER')";
    private final ShopCatalog catalog;
    private final ShopOrders orders;

    private boolean staff() { return SecurityUtils.hasAnyRole("STAFF","OWNER"); }

    @GetMapping("/catalog")
    public ApiResponse<Catalog> catalog() { return ApiResponse.ok(catalog.read(staff())); }

    @PostMapping("/products")
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<UUID> addProduct(@Valid @RequestBody Product product) {
        return ApiResponse.ok(catalog.saveProduct(null,product));
    }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<UUID> editProduct(@PathVariable UUID id,@Valid @RequestBody Product product) {
        return ApiResponse.ok(catalog.saveProduct(id,product));
    }

    @PostMapping("/variants")
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<UUID> addVariant(@Valid @RequestBody Variant variant) {
        return ApiResponse.ok(catalog.saveVariant(null,variant));
    }

    @PutMapping("/variants/{id}")
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<UUID> editVariant(@PathVariable UUID id,@Valid @RequestBody Variant variant) {
        return ApiResponse.ok(catalog.saveVariant(id,variant));
    }

    @PostMapping("/orders")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<ShopOrders.Order> create(@Valid @RequestBody ShopOrders.Request request) {
        return ApiResponse.ok(orders.create(requireCurrentUserId(),request));
    }

    @GetMapping("/orders")
    public ApiResponse<List<ShopOrders.Detail>> orders(@RequestParam(defaultValue="false") boolean mine) {
        return ApiResponse.ok(orders.list(!mine && staff() ? null : requireCurrentUserId()));
    }

    @GetMapping("/addons")
    @PreAuthorize(MANAGE)
    public ApiResponse<List<ShopOrders.Addon>> addons() {
        return ApiResponse.ok(orders.addons());
    }

    @GetMapping("/orders/{id}")
    public ApiResponse<ShopOrders.Order> get(@PathVariable UUID id) {
        return ApiResponse.ok(orders.get(id,staff() ? null : requireCurrentUserId()));
    }

    @PostMapping("/orders/{id}/cancel")
    public ApiResponse<ShopOrders.Order> cancel(@PathVariable UUID id) {
        return ApiResponse.ok(orders.cancel(id,staff() ? null : requireCurrentUserId()));
    }

    @PostMapping("/orders/{id}/confirm")
    @PreAuthorize(MANAGE)
    public ApiResponse<ShopOrders.Order> confirm(@PathVariable UUID id) {
        return ApiResponse.ok(orders.confirm(id,requireCurrentUserId()));
    }

    @PostMapping("/orders/{id}/complete")
    @PreAuthorize(MANAGE)
    public ApiResponse<ShopOrders.Order> complete(@PathVariable UUID id) {
        return ApiResponse.ok(orders.complete(id,requireCurrentUserId()));
    }
}
