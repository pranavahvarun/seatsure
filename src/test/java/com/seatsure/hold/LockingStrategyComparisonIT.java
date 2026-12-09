package com.seatsure.hold;

import com.seatsure.common.ConflictException;
import com.seatsure.support.Concurrently;
import com.seatsure.support.Concurrently.Outcome;
import com.seatsure.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The same flash sale against all three locking strategies: 2,000 buyers, 64 at a time, each wanting
 * two neighbouring seats out of a "hot" block of 200. Every run must be correct (0 oversold,
 * all-or-nothing). To be fair, the JVM is warmed up first, then the strategies run in all 6 possible
 * orders (each one goes first, second and third exactly twice); the table shows the median of the 6 runs.
 */
class LockingStrategyComparisonIT extends IntegrationTest {

    private static final int REQUESTS = 2_000;
    private static final int THREADS = 64;
    private static final int HOT_SEATS = 200;

    @Autowired
    HoldService holds;

    /** What one buyer experienced. */
    record Attempt(long nanos, boolean won) { }

    /** One measured run of one strategy. */
    record Run(long won, long lost, double reqPerSec, double p50ms, double p99ms) { }

    @Test
    @DisplayName("Flash sale: every locking strategy is correct; compare their speed")
    void compare() throws Exception {
        long[][] pairs = pairs(new Random(2027));                 // identical workload for every run
        LockingStrategy[] all = LockingStrategy.values();

        for (LockingStrategy s : all) {                           // warm-up: JIT, connection pool, Postgres caches
            Concurrently.run(1_000, THREADS, i -> attempt(s, i, pairs[i]));
            reset();
        }

        Map<LockingStrategy, List<Run>> runs = new EnumMap<>(LockingStrategy.class);
        List<List<LockingStrategy>> orders = permutations(List.of(all));   // A-P-O, A-O-P, P-A-O, ... (6)
        for (List<LockingStrategy> order : orders) {
            for (LockingStrategy s : order) {
                runs.computeIfAbsent(s, x -> new ArrayList<>()).add(measure(s, pairs));
                reset();
            }
        }

        System.out.printf("%n[proof] locking strategies: %d requests x %d orders, %d threads, pairs from %d hot seats (median)%n",
                REQUESTS, orders.size(), THREADS, HOT_SEATS);
        System.out.printf("%-14s %6s %6s %8s %7s %7s%n", "strategy", "won", "409", "req/s", "p50 ms", "p99 ms");
        for (LockingStrategy s : all) {
            List<Run> r = runs.get(s);
            System.out.printf("%-14s %6d %6d %8.0f %7.1f %7.1f%n", s, r.get(0).won(), r.get(0).lost(),
                    median(r.stream().mapToDouble(Run::reqPerSec).toArray()),
                    median(r.stream().mapToDouble(Run::p50ms).toArray()),
                    median(r.stream().mapToDouble(Run::p99ms).toArray()));
        }
    }

    private Run measure(LockingStrategy strategy, long[][] pairs) throws Exception {
        long start = System.nanoTime();
        List<Outcome<Attempt>> results = Concurrently.run(REQUESTS, THREADS, i -> attempt(strategy, i, pairs[i]));
        double seconds = (System.nanoTime() - start) / 1e9;

        // correctness first: only 409s allowed, held seats match winning holds, nothing half-held
        long unexpected = results.stream().filter(r -> !r.ok()).count();
        long won = results.stream().filter(r -> r.ok() && r.value().won()).count();
        assertThat(unexpected).as(strategy + ": errors other than 409").isZero();
        assertThat(count("SELECT count(*) FROM seat WHERE status = 'HELD'")).as(strategy + ": held seats").isEqualTo((int) (2 * won));
        assertThat(count("SELECT count(*) FROM hold WHERE status = 'ACTIVE'")).as(strategy + ": active holds").isEqualTo((int) won);

        long[] ns = results.stream().mapToLong(r -> r.value().nanos()).sorted().toArray();
        return new Run(won, REQUESTS - won, REQUESTS / seconds, percentile(ns, 50) / 1e6, percentile(ns, 99) / 1e6);
    }

    private Attempt attempt(LockingStrategy strategy, int i, long[] pair) {
        long t0 = System.nanoTime();
        try {
            holds.createHold(EVENT_ID, "buyer-" + i, List.of(pair[0], pair[1]), strategy);
            return new Attempt(System.nanoTime() - t0, true);
        } catch (ConflictException e) {
            return new Attempt(System.nanoTime() - t0, false);
        }
    }

    private void reset() {
        jdbc.update("UPDATE seat SET status = 'AVAILABLE', hold_id = NULL, version = 0");
        jdbc.update("DELETE FROM hold");
    }

    private static long[][] pairs(Random rnd) {
        long[][] pairs = new long[REQUESTS][];
        for (int i = 0; i < REQUESTS; i++) {
            long first = 1 + rnd.nextInt(HOT_SEATS - 1);
            pairs[i] = new long[]{first, first + 1};
        }
        return pairs;
    }

    private static long percentile(long[] sorted, int p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(idx, sorted.length - 1))];
    }

    /** Every ordering of the list. */
    private static <T> List<List<T>> permutations(List<T> items) {
        if (items.size() <= 1) return List.of(items);
        List<List<T>> out = new ArrayList<>();
        for (T first : items) {
            List<T> rest = new ArrayList<>(items);
            rest.remove(first);
            for (List<T> tail : permutations(rest)) {
                List<T> p = new ArrayList<>();
                p.add(first);
                p.addAll(tail);
                out.add(p);
            }
        }
        return out;
    }

    /** Median; for an even count, the average of the two middle values. */
    private static double median(double[] v) {
        double[] s = v.clone();
        java.util.Arrays.sort(s);
        int m = s.length / 2;
        return s.length % 2 == 0 ? (s[m - 1] + s[m]) / 2 : s[m];
    }
}
