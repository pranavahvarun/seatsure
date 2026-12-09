-- Run ~15 s after k6 finishes. Healthy result: bookings = booked_seats = notified_bookings,
-- outbox_pending = 0, duplicate_notifications = 0.
WITH ev AS (SELECT id FROM event WHERE name = 'Drill Night')
SELECT
  (SELECT count(*) FROM booking b JOIN ev ON b.event_id = ev.id)                        AS bookings,
  (SELECT count(*) FROM seat s JOIN ev ON s.event_id = ev.id WHERE s.status = 'BOOKED') AS booked_seats,
  (SELECT count(*) FROM outbox WHERE published_at IS NULL)                              AS outbox_pending,
  (SELECT count(DISTINCT n.booking_id) FROM notifications.notification n
     JOIN booking b ON b.id = n.booking_id JOIN ev ON b.event_id = ev.id)               AS notified_bookings,
  (SELECT count(*) - count(DISTINCT booking_id) FROM notifications.notification)        AS duplicate_notifications;
