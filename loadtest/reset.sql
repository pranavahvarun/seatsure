-- Put event 1 back to "all 500 seats available" before a load test run.
UPDATE seat SET status = 'AVAILABLE', hold_id = NULL WHERE event_id = 1;
DELETE FROM booking;
DELETE FROM outbox;
DELETE FROM hold;
SELECT count(*) AS available_seats FROM seat WHERE event_id = 1 AND status = 'AVAILABLE';
