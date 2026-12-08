package com.seatsure.booking;

import com.seatsure.booking.BookingDtos.ConfirmResult;
import com.seatsure.common.ConflictException;
import com.seatsure.common.GoneException;
import com.seatsure.hold.HoldDtos.HoldResponse;
import com.seatsure.hold.HoldService;
import com.seatsure.support.Concurrently;
import com.seatsure.support.Concurrently.Outcome;
import com.seatsure.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Retries and double-clicks must never create two bookings or charge twice. */
class BookingIdempotencyIT extends IntegrationTest {

    @Autowired HoldService holds;
    @Autowired BookingService bookings;

    @Test
    @DisplayName("50 parallel retries with the same Idempotency-Key -> exactly 1 booking, 49 replays")
    void sameKeyRetries_oneBooking() throws Exception {
        HoldResponse h = holds.createHold(EVENT_ID, "alice", List.of(20L, 21L));

        List<Outcome<ConfirmResult>> results = Concurrently.run(50, 50,
                i -> bookings.confirm(h.holdId(), "alice", "checkout-123"));

        assertThat(results).allMatch(Outcome::ok);
        assertThat(results.stream().map(r -> r.value().booking().bookingId()).distinct()).hasSize(1);
        assertThat(results.stream().filter(r -> !r.value().replayed()).count()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM booking")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox WHERE type = 'BookingConfirmed'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM seat WHERE status = 'BOOKED'")).isEqualTo(2);
        System.out.println("[proof] 50 parallel retries, same key -> 1 booking, 1 outbox event, 49 replays");
    }

    @Test
    @DisplayName("20 parallel confirms of one hold with DIFFERENT keys -> 1 booking, 19 conflicts")
    void differentKeys_oneBooking() throws Exception {
        HoldResponse h = holds.createHold(EVENT_ID, "bob", List.of(30L));

        List<Outcome<ConfirmResult>> results = Concurrently.run(20, 20,
                i -> bookings.confirm(h.holdId(), "bob", "key-" + i));

        assertThat(results.stream().filter(Outcome::ok).count()).isEqualTo(1);
        assertThat(results.stream().filter(r -> r.error() instanceof ConflictException).count()).isEqualTo(19);
        assertThat(count("SELECT count(*) FROM booking")).isEqualTo(1);
    }

    @Test
    @DisplayName("Confirming an expired hold returns 410 Gone and books nothing")
    void expiredHold_isGone() {
        HoldResponse h = holds.createHold(EVENT_ID, "carol", List.of(40L));
        jdbc.update("UPDATE hold SET expires_at = now() - interval '1 second' WHERE id = ?", h.holdId());

        assertThatThrownBy(() -> bookings.confirm(h.holdId(), "carol", "k1")).isInstanceOf(GoneException.class);
        assertThat(count("SELECT count(*) FROM booking")).isZero();
        assertThat(count("SELECT count(*) FROM seat WHERE id = 40 AND status = 'BOOKED'")).isZero();
    }

    @Test
    @DisplayName("Reusing an Idempotency-Key for a different hold is rejected")
    void keyReuseForDifferentRequest_conflict() {
        HoldResponse a = holds.createHold(EVENT_ID, "dave", List.of(50L));
        HoldResponse b = holds.createHold(EVENT_ID, "dave", List.of(51L));
        bookings.confirm(a.holdId(), "dave", "same-key");

        assertThatThrownBy(() -> bookings.confirm(b.holdId(), "dave", "same-key"))
                .isInstanceOf(ConflictException.class);
    }
}
