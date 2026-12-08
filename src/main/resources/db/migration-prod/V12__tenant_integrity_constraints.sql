-- Enforce tenant consistency between branches, tables, and feedbacks.
-- Fail safely if existing data violates the relationships.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM tables t
        JOIN branches b ON b.id = t.branch_id
        WHERE t.restaurant_id <> b.restaurant_id
    ) THEN
        RAISE EXCEPTION
            'V12 aborted: tables exist whose restaurant differs from their branch';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM feedbacks f
        JOIN tables t ON t.id = f.table_id
        WHERE f.restaurant_id <> t.restaurant_id
           OR f.branch_id <> t.branch_id
    ) THEN
        RAISE EXCEPTION
            'V12 aborted: feedbacks exist whose tenant or branch differs from their table';
    END IF;
END
$$;

-- Composite candidate keys required by the foreign keys below.
ALTER TABLE branches
    ADD CONSTRAINT uq_branches_restaurant_id_id
    UNIQUE (restaurant_id, id);

ALTER TABLE tables
    ADD CONSTRAINT uq_tables_restaurant_branch_id
    UNIQUE (restaurant_id, branch_id, id);

-- A table must belong to the same restaurant as its branch.
ALTER TABLE tables
    ADD CONSTRAINT fk_tables_restaurant_branch
    FOREIGN KEY (restaurant_id, branch_id)
    REFERENCES branches (restaurant_id, id)
    ON DELETE CASCADE;

-- Feedback tenant, branch, and table must all describe the same ownership.
ALTER TABLE feedbacks
    ADD CONSTRAINT fk_feedbacks_restaurant_branch_table
    FOREIGN KEY (restaurant_id, branch_id, table_id)
    REFERENCES tables (restaurant_id, branch_id, id)
    ON DELETE CASCADE;
