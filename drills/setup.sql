-- Creates (or resets) "Drill Night": 4,000 seats, enough for 3 minutes of 10 bookings/second.
DO $$
DECLARE ev BIGINT;
BEGIN
  SELECT id INTO ev FROM event WHERE name = 'Drill Night';
  IF ev IS NULL THEN
    INSERT INTO event (name, venue, starts_at)
    VALUES ('Drill Night', 'SSN Open Air Theatre', TIMESTAMPTZ '2027-04-10 19:00:00+05:30')
    RETURNING id INTO ev;
    INSERT INTO seat (event_id, row_label, seat_number, price)
    SELECT ev, 'D' || r, n, 200 FROM generate_series(1, 40) AS r, generate_series(1, 100) AS n;
  ELSE
    UPDATE seat SET status = 'AVAILABLE', hold_id = NULL WHERE event_id = ev;
    DELETE FROM booking WHERE event_id = ev;
    DELETE FROM hold WHERE event_id = ev;
  END IF;
END $$;
SELECT e.id AS drill_event_id, count(s.*) AS available_seats
  FROM event e JOIN seat s ON s.event_id = e.id AND s.status = 'AVAILABLE'
 WHERE e.name = 'Drill Night' GROUP BY e.id;
