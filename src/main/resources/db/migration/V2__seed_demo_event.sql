-- Demo data: one fest show with 500 seats (rows A-T x 25 seats)
INSERT INTO event (name, venue, starts_at)
VALUES ('SSN Fest 2027 - Pro Show', 'SSN Main Auditorium', TIMESTAMPTZ '2027-03-20 18:30:00+05:30');

INSERT INTO seat (event_id, row_label, seat_number, price)
SELECT 1,
       chr(64 + r),                                   -- 1 -> 'A', 20 -> 'T'
       n,
       CASE WHEN r <= 5 THEN 500 WHEN r <= 12 THEN 300 ELSE 150 END   -- front rows cost more
FROM generate_series(1, 20) AS r,
     generate_series(1, 25) AS n;
