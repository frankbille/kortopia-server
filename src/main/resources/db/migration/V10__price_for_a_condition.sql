-- A copy with a condition is worth a share of the usual price (CardCondition.kt), so all days are worked out again, after the start and beside everything else.
-- The server from before has to be stopped by now, as it is in Docker Compose and Coolify. One that still ran could work them out without the condition, and they
-- would count as done.
UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1;
