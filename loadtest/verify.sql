-- After a load test: prove nothing was oversold or double-booked.
SELECT
  (SELECT count(*) FROM seat WHERE event_id = 1 AND status = 'BOOKED')               AS booked_seats,
  (SELECT count(*) FROM booking WHERE event_id = 1 AND status = 'CONFIRMED')         AS bookings,
  (SELECT count(*) FROM seat s WHERE s.status = 'BOOKED'
     AND NOT EXISTS (SELECT 1 FROM booking b WHERE b.hold_id = s.hold_id))           AS booked_seats_without_booking,
  (SELECT coalesce(sum(amount), 0) FROM booking WHERE event_id = 1)                  AS money_taken,
  (SELECT coalesce(sum(price), 0) FROM seat WHERE event_id = 1 AND status = 'BOOKED') AS value_of_booked_seats;
