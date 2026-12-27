ALTER TABLE feedbacks ADD COLUMN dining_session_id UUID;
ALTER TABLE feedbacks ADD CONSTRAINT fk_feedback_dining_session FOREIGN KEY (dining_session_id) REFERENCES dining_sessions (id) ON DELETE SET NULL;
CREATE UNIQUE INDEX uq_feedback_one_per_dining_session ON feedbacks (dining_session_id) WHERE dining_session_id IS NOT NULL;
CREATE INDEX idx_feedback_session_created ON feedbacks (dining_session_id, created_at DESC);
