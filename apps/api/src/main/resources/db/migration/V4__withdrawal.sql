-- What a withdrawal leaves behind; nothing here refers to a user (see docs/adr/0003-withdrawal.md). The ledger of
-- withdrawn users lives outside the database, so a restore can't roll it back.

-- Consumption of withdrawn users, summed per week (Monday, Asia/Seoul) with no user id or precise time. Everyone's
-- weekly consumption is this plus the live article_state_changes of that week.
CREATE TABLE withdrawn_weekly_consumption (
    week_start date PRIMARY KEY,
    consumption bigint NOT NULL,
    CONSTRAINT withdrawn_weekly_consumption_monday CHECK (extract(isodow FROM week_start) = 1)
);

-- Handles of withdrawn users, never issued again: newsletters keep mailing a withdrawn address, and a new owner must
-- not receive that mail. Only the handle is kept.
CREATE TABLE retired_handles (
    handle text PRIMARY KEY
);
