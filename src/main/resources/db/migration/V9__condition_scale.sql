-- The condition of a copy is one of the steps in CardCondition.kt, or empty when it isn't set. Before this it could be any text. No copy and no history is
-- removed. A step that is added later needs a migration that makes both checks again with the new code.

-- A server that is still running can't save another text meanwhile. In the order that everybody takes them, the user first.
LOCK TABLE app_user, portfolio_copy, portfolio_copy_past IN EXCLUSIVE MODE;

CREATE TEMPORARY TABLE condition_step (code TEXT PRIMARY KEY) ON COMMIT DROP;
INSERT INTO condition_step VALUES (''), ('mint'), ('near-mint'), ('excellent'), ('good'), ('light-played'), ('played'), ('poor');

-- Text that wasn't one of the codes, as it was saved, so that nothing is lost without a trace. Only this migration writes here, and the program doesn't read it.
CREATE TABLE portfolio_condition_replaced (
    user_id  TEXT NOT NULL,
    copy_id  TEXT NOT NULL,
    until_at BIGINT NOT NULL, -- as in portfolio_copy_past, or 0 for what the copy was at the update
    was      TEXT NOT NULL,
    became   TEXT NOT NULL,
    PRIMARY KEY (user_id, copy_id, until_at),
    FOREIGN KEY (user_id, copy_id) REFERENCES portfolio_copy (user_id, id) ON DELETE CASCADE
);

-- A code written in another way, such as 'Near Mint' or 'near_mint', becomes that code. Anything else becomes not set: a guess could be wrong, and the user
-- wouldn't see that it was one.
INSERT INTO portfolio_condition_replaced (user_id, copy_id, until_at, was, became)
SELECT saved.user_id, saved.copy_id, saved.until_at, saved.condition, COALESCE(step.code, '')
FROM (
    SELECT user_id, id AS copy_id, 0 AS until_at, condition FROM portfolio_copy
    UNION ALL
    SELECT user_id, copy_id, until_at, condition FROM portfolio_copy_past
) saved
LEFT JOIN condition_step step ON step.code = trim(BOTH '-' FROM regexp_replace(lower(saved.condition), '[\s_-]+', '-', 'g'))
WHERE saved.condition NOT IN (SELECT code FROM condition_step);

-- The copies get the user's next number, as with any other change, so that the phones hear of it.
UPDATE app_user SET portfolio_rev = portfolio_rev + 1
WHERE id IN (SELECT user_id FROM portfolio_condition_replaced WHERE until_at = 0);

UPDATE portfolio_copy
SET condition = replaced.became, rev = app_user.portfolio_rev
FROM portfolio_condition_replaced replaced JOIN app_user ON app_user.id = replaced.user_id
WHERE portfolio_copy.user_id = replaced.user_id AND portfolio_copy.id = replaced.copy_id AND replaced.until_at = 0;

UPDATE portfolio_copy_past
SET condition = replaced.became
FROM portfolio_condition_replaced replaced
WHERE portfolio_copy_past.user_id = replaced.user_id AND portfolio_copy_past.copy_id = replaced.copy_id
    AND portfolio_copy_past.until_at = replaced.until_at;

-- The value of each day isn't marked: no price depends on the condition yet.

ALTER TABLE portfolio_copy ADD CONSTRAINT portfolio_copy_condition_check
    CHECK (condition IN ('', 'mint', 'near-mint', 'excellent', 'good', 'light-played', 'played', 'poor'));
ALTER TABLE portfolio_copy_past ADD CONSTRAINT portfolio_copy_past_condition_check
    CHECK (condition IN ('', 'mint', 'near-mint', 'excellent', 'good', 'light-played', 'played', 'poor'));
