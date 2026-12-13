package com.petcare.platform.shop;

import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ShopCatalog {
    private final JdbcClient db;

    public record Category(UUID id, String code, String name) {}
    public record Product(UUID id, @NotNull UUID categoryId, @NotBlank @Size(max=150) String name,
                          @Size(max=2000) String description, @NotNull @Pattern(regexp="DOG|CAT|BOTH") String species,
                          @Size(max=1000) @Pattern(regexp="(https?://[^\\s]+)?") String imageUrl,
                          @Size(max=500) String allergenTags, @NotNull Boolean active) {}
    public record Variant(UUID id, @NotNull UUID productId, @NotBlank @Size(max=60) String sku,
                          @NotBlank @Size(max=100) String label,
                          @PositiveOrZero @Digits(integer=4,fraction=2) BigDecimal minWeightKg,
                          @Positive @Digits(integer=4,fraction=2) BigDecimal maxWeightKg,
                          @Positive @Max(1000000000) long price, Boolean available,
                          @NotNull Boolean active) {}
    public record Catalog(List<Category> categories, List<Product> products, List<Variant> variants) {}

    @Transactional(readOnly=true)
    public Catalog read(boolean manage) {
        var categories = db.sql("select * from product_categories order by code desc").query(Category.class).list();
        var products = db.sql("""
                select *, is_active as active from products where is_active or ? order by name
                """).param(manage).query(Product.class).list();
        // Older clients read "available". It now reflects listing status only.
        var variants = db.sql("""
                select v.*, v.is_active as active, (v.is_active and p.is_active) as available
                from product_variants v join products p on p.id=v.product_id
                where (v.is_active and p.is_active) or ? order by v.price,v.sku
                """).param(manage).query(Variant.class).list();
        return new Catalog(categories,products,variants);
    }

    @Transactional
    public UUID saveProduct(UUID id, Product p) {
        String code = category(p.categoryId());
        if (id != null) {
            db.sql("select id from products where id=? for update").param(id).query(UUID.class)
                    .optional().orElseThrow(() -> new ResourceNotFoundException("Product",id));
            if ("CLOTHING".equals(code) && db.sql("""
                    select exists(select 1 from product_variants where product_id=? and min_weight_kg is null)
                    """).param(id).query(Boolean.class).single())
                throw new BusinessException("Cần nhập khoảng cân nặng cho tất cả các size.");
        }
        String sql = id == null ? """
                insert into products(category_id,name,description,species,image_url,allergen_tags,is_active)
                values(?,?,?,?,?,?,?) returning id
                """ : """
                update products set category_id=?,name=?,description=?,species=?,image_url=?,allergen_tags=?,is_active=?
                where id=? returning id
                """;
        var query = db.sql(sql).params(p.categoryId(),p.name().strip(),p.description(),p.species(),p.imageUrl(),
                p.allergenTags()==null ? "" : p.allergenTags().strip(),p.active());
        if (id != null) query.param(id);
        return query.query(UUID.class).single();
    }

    private String category(UUID id) {
        return db.sql("select code from product_categories where id=?").param(id).query(String.class)
                .optional().orElseThrow(() -> new ResourceNotFoundException("Category",id));
    }

    @Transactional
    public UUID saveVariant(UUID id, Variant v) {
        UUID categoryId = db.sql("select category_id from products where id=? for update")
                .param(v.productId()).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Product",v.productId()));
        if ((v.minWeightKg()==null) != (v.maxWeightKg()==null)
                || (v.minWeightKg()==null && "CLOTHING".equals(category(categoryId)))
                || (v.minWeightKg()!=null && v.maxWeightKg().compareTo(v.minWeightKg())<0))
            throw new BusinessException("Khoảng cân nặng không hợp lệ.");
        if (id != null) {
            db.sql("select id from product_variants where id=? and product_id=? for update")
                    .params(id,v.productId()).query(UUID.class).optional()
                    .orElseThrow(() -> new ResourceNotFoundException("Variant",id));
        }
        String sql = id == null ? """
                insert into product_variants(product_id,sku,label,min_weight_kg,max_weight_kg,price,is_active)
                values(?,?,?,?,?,?,?) returning id
                """ : """
                update product_variants set product_id=?,sku=?,label=?,min_weight_kg=?,max_weight_kg=?,price=?,
                is_active=? where id=? returning id
                """;
        var query = db.sql(sql).params(v.productId(),v.sku().strip(),v.label().strip(),v.minWeightKg(),
                v.maxWeightKg(),v.price(),v.active());
        if (id != null) query.param(id);
        return query.query(UUID.class).single();
    }
}
