-- One row per state write that changed an article's state (Pick, Discard or Undo), stamped with the server's arrival
-- time. consumption is +1 for Received -> Picked/Discarded, -1 for a write back to Received, and 0 between Picked and
-- Discarded, so a user's consumption over a period is the sum over that period. Undo rows also feed the undo rate.
CREATE TABLE article_state_changes (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    user_id uuid NOT NULL,
    article_id uuid NOT NULL,
    from_state text NOT NULL,
    to_state text NOT NULL,
    consumption smallint NOT NULL,
    changed_at timestamptz NOT NULL,
    FOREIGN KEY (user_id, article_id) REFERENCES user_article_states (user_id, article_id) ON DELETE CASCADE,
    CONSTRAINT article_state_changes_states_check CHECK (
        from_state IN ('received', 'picked', 'discarded') AND to_state IN ('received', 'picked', 'discarded')
        AND from_state <> to_state
    ),
    CONSTRAINT article_state_changes_consumption_check CHECK (consumption IN (-1, 0, 1))
);
CREATE INDEX article_state_changes_user_changed_idx ON article_state_changes (user_id, changed_at);
