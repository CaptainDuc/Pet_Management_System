ALTER TABLE pets ADD COLUMN allergies varchar(500);

CREATE TABLE product_categories (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(16) UNIQUE NOT NULL CHECK (code IN ('FOOD','CLOTHING','CARE')),
    name varchar(60) UNIQUE NOT NULL
);

CREATE TABLE products (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    category_id uuid NOT NULL REFERENCES product_categories,
    name varchar(150) NOT NULL,
    description text,
    species varchar(4) NOT NULL CHECK (species IN ('DOG','CAT','BOTH')),
    image_url text,
    allergen_tags varchar(500) NOT NULL DEFAULT '',
    is_active boolean NOT NULL DEFAULT true
);

CREATE TABLE product_variants (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id uuid NOT NULL REFERENCES products,
    sku varchar(60) UNIQUE NOT NULL,
    label varchar(100) NOT NULL,
    min_weight_kg numeric(6,2) CHECK (min_weight_kg >= 0),
    max_weight_kg numeric(6,2) CHECK (max_weight_kg >= min_weight_kg),
    price numeric(14,0) NOT NULL CHECK (price > 0),
    is_available boolean NOT NULL DEFAULT true,
    is_active boolean NOT NULL DEFAULT true,
    CHECK ((min_weight_kg IS NULL) = (max_weight_kg IS NULL))
);
CREATE INDEX variants_product ON product_variants(product_id);

CREATE TABLE product_orders (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id uuid NOT NULL REFERENCES users,
    pet_id uuid REFERENCES pets,
    booking_id uuid REFERENCES bookings,
    pickup_code varchar(12) NOT NULL UNIQUE DEFAULT upper(substr(replace(gen_random_uuid()::text,'-',''),1,12)),
    status varchar(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','CONFIRMED','READY_FOR_PICKUP','COMPLETED','CANCELLED')),
    total_amount numeric(14,0) NOT NULL CHECK (total_amount > 0),
    discount_amount numeric(14,0) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
    payment_status varchar(20) NOT NULL DEFAULT 'UNPAID'
        CHECK (payment_status IN ('UNPAID','PARTIALLY_PAID','PAID','REFUND_REVIEW')),
    payment_method varchar(20) NOT NULL DEFAULT 'VIETQR',
    paid_at timestamptz,
    payment_order_code varchar(50) UNIQUE,
    received_amount numeric(14,2) NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    confirmed_at timestamptz,
    confirmed_by uuid REFERENCES users,
    completed_at timestamptz,
    completed_by uuid REFERENCES users,
    CHECK ((payment_status='PAID') = (status IN ('READY_FOR_PICKUP','COMPLETED')))
);
CREATE INDEX product_orders_customer ON product_orders(customer_id, created_at DESC);
CREATE INDEX product_orders_status ON product_orders(status,created_at DESC);

CREATE TABLE product_order_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES product_orders,
    variant_id uuid NOT NULL REFERENCES product_variants,
    product_name varchar(150) NOT NULL,
    variant_label varchar(100) NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price numeric(14,0) NOT NULL CHECK (unit_price > 0),
    subtotal numeric(14,0) NOT NULL CHECK (subtotal = quantity * unit_price),
    UNIQUE(order_id, variant_id)
);
CREATE INDEX product_items_variant ON product_order_items(variant_id);

