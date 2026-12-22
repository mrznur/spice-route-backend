-- V17: Restaurant-wide menu catalog foundation.
-- Categories and items are shared by all branches; branch overrides are added separately.
CREATE TABLE menu_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    restaurant_id UUID NOT NULL REFERENCES restaurants (id) ON DELETE CASCADE,
    name VARCHAR(80) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_menu_categories_restaurant_name UNIQUE (restaurant_id, name),
    CONSTRAINT uq_menu_categories_id_restaurant UNIQUE (id, restaurant_id)
);

CREATE INDEX idx_menu_categories_restaurant_active_order
    ON menu_categories (restaurant_id, is_active, sort_order, name);

CREATE TABLE menu_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    restaurant_id UUID NOT NULL REFERENCES restaurants (id) ON DELETE CASCADE,
    category_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    price NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    image_url VARCHAR(2048),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    is_available BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_menu_items_category_tenant
        FOREIGN KEY (category_id, restaurant_id)
        REFERENCES menu_categories (id, restaurant_id)
        ON DELETE RESTRICT
);

CREATE INDEX idx_menu_items_restaurant_category_active_order
    ON menu_items (restaurant_id, category_id, is_active, sort_order, name);
