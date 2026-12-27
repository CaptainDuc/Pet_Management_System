-- Feedback revisions stay unique even after a customer starts learning again.
ALTER TABLE recommendation_preferences
    ADD COLUMN paused BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN reset_revision BIGINT NOT NULL DEFAULT 0 CHECK (reset_revision BETWEEN 0 AND feedback_count),
    ADD COLUMN control_version BIGINT NOT NULL DEFAULT 0 CHECK (control_version >= 0);
