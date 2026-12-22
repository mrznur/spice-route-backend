ALTER TABLE feedbacks
    ADD COLUMN food_rating SMALLINT,
    ADD COLUMN food_comment TEXT,
    ADD COLUMN service_rating SMALLINT,
    ADD COLUMN service_comment TEXT,
    ADD COLUMN ambience_rating SMALLINT,
    ADD COLUMN ambience_comment TEXT;

ALTER TABLE feedbacks
    ADD CONSTRAINT chk_feedback_food_rating
        CHECK (food_rating IS NULL OR food_rating BETWEEN 1 AND 5),
    ADD CONSTRAINT chk_feedback_service_rating
        CHECK (service_rating IS NULL OR service_rating BETWEEN 1 AND 5),
    ADD CONSTRAINT chk_feedback_ambience_rating
        CHECK (ambience_rating IS NULL OR ambience_rating BETWEEN 1 AND 5);
