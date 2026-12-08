package com.seatsure.hold;

import com.seatsure.common.ConflictException;
import com.seatsure.hold.HoldDtos.HoldResponse;
import com.seatsure.support.Concurrently;
import com.seatsure.support.Concurrently.Outcome;
import com.seatsure.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The core guarantee: under heavy concurrency, no seat is ever given to two people. */
class HoldConcurrencyIT extends IntegrationTest {

    @Autowired
    HoldService holds;

    @Test
    @DisplayName("200 users grab the same seat at the same instant -> exactly 1 wins, 0 oversold")
    void sameSeat_exactlyOneWinner() throws Exception {
        int users = 200;
        List<Outcome<HoldResponse>> results = Concurrently.run(users, 64,
                i -> holds.createHold(EVENT_ID, "user-" + i, List.of(1L)));

        long winners = results.stream().filter(Outcome::ok).count();
        long conflicts = results.stream().filter(r -> r.error() instanceof ConflictException).count();

        assertThat(winners).isEqualTo(1);
        assertThat(conflicts).isEqualTo(users - 1);
        assertThat(count("SELECT count(*) FROM seat WHERE id = 1 AND status = 'HELD'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM hold WHERE status = 'ACTIVE'")).isEqualTo(1);
        System.out.printf("[proof] same seat: %d requests -> %d winner, %d conflicts, 0 oversold%n",
                users, winners, conflicts);
    }

    @Test
    @DisplayName("1,000 requests for 500 seats -> every held seat belongs to exactly one successful hold")
    void flashSale_noOversell() throws Exception {
        int requests = 1000;
        Random rnd = new Random(42);
        long[] wanted = LongStream.range(0, requests).map(i -> 1 + rnd.nextInt(500)).toArray();

        List<Outcome<HoldResponse>> results = Concurrently.run(requests, 64,
                i -> holds.createHold(EVENT_ID, "fan-" + i, List.of(wanted[i])));

        long winners = results.stream().filter(Outcome::ok).count();
        long distinctSeatsWanted = LongStream.of(wanted).distinct().count();
        int heldSeats = count("SELECT count(*) FROM seat WHERE status = 'HELD'");
        int activeHolds = count("SELECT count(*) FROM hold WHERE status = 'ACTIVE'");

        // one winner per distinct seat that someone asked for; held seats == successful holds
        assertThat(winners).isEqualTo(distinctSeatsWanted);
        assertThat(heldSeats).isEqualTo((int) winners);
        assertThat(activeHolds).isEqualTo((int) winners);
        assertThat(results.stream().filter(r -> !r.ok())
                .allMatch(r -> r.error() instanceof ConflictException)).isTrue();
        System.out.printf("[proof] flash sale: %d requests, %d distinct seats wanted -> %d holds, %d seats held, 0 oversold%n",
                requests, distinctSeatsWanted, winners, heldSeats);
    }

    @Test
    @DisplayName("Overlapping multi-seat holds are all-or-nothing: no half-held seat sets")
    void overlappingPairs_allOrNothing() throws Exception {
        int users = 150;
        Random rnd = new Random(7);
        long[][] pairs = new long[users][];
        for (int i = 0; i < users; i++) {
            long a = 1 + rnd.nextInt(30), b;
            do { b = 1 + rnd.nextInt(30); } while (b == a);
            pairs[i] = new long[]{a, b};
        }

        List<Outcome<HoldResponse>> results = Concurrently.run(users, 64,
                i -> holds.createHold(EVENT_ID, "pair-" + i, List.of(pairs[i][0], pairs[i][1])));

        long winners = results.stream().filter(Outcome::ok).count();
        assertThat(winners).isPositive();
        // every winning hold owns exactly 2 seats, and nothing else is held
        assertThat(count("SELECT count(*) FROM seat WHERE status = 'HELD'")).isEqualTo((int) (2 * winners));
        assertThat(count("""
                SELECT count(*) FROM hold h
                 WHERE h.status = 'ACTIVE'
                   AND (SELECT count(*) FROM seat s WHERE s.hold_id = h.id) <> 2
                """)).isZero();
        // failed attempts left nothing behind (their hold rows were rolled back)
        assertThat(count("SELECT count(*) FROM hold")).isEqualTo((int) winners);
        System.out.printf("[proof] overlapping pairs: %d requests -> %d full holds, 0 partial%n", users, winners);
    }

    @Test
    @DisplayName("Expired holds are released by the expiry job and their seats go back on sale")
    void expiredHoldsAreReleased() {
        HoldResponse h = holds.createHold(EVENT_ID, "late-user", List.of(10L, 11L));
        jdbc.update("UPDATE hold SET expires_at = now() - interval '1 minute' WHERE id = ?", h.holdId());

        int expired = holds.expireBatch(100);

        assertThat(expired).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM seat WHERE id IN (10, 11) AND status = 'AVAILABLE'")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM hold WHERE id = ?", String.class, h.holdId()))
                .isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("Cancelling a hold releases its seats immediately")
    void cancelReleasesSeats() {
        HoldResponse h = holds.createHold(EVENT_ID, "alice", List.of(5L));
        holds.cancelHold(h.holdId(), "alice");
        assertThat(count("SELECT count(*) FROM seat WHERE id = 5 AND status = 'AVAILABLE'")).isEqualTo(1);
    }
}
