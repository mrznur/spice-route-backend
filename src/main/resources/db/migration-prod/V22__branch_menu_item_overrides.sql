CREATE TABLE branch_menu_item_overrides (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    branch_id UUID NOT NULL REFERENCES branches (id) ON DELETE CASCADE,
    menu_item_id UUID NOT NULL REFERENCES menu_items (id) ON DELETE CASCADE,
    price NUMERIC(12, 2) CHECK (price >= 0),
    is_available BOOLEAN,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_branch_menu_item_overrides_branch_item UNIQUE (branch_id, menu_item_id),
    CONSTRAINT chk_branch_menu_item_overrides_has_value
        CHECK (price IS NOT NULL OR is_available IS NOT NULL)
);

CREATE INDEX idx_branch_menu_item_overrides_branch
    ON branch_menu_item_overrides (branch_id);
