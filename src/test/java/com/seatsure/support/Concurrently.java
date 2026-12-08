package com.seatsure.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.IntFunction;

/**
 * Runs N tasks at the same instant: every thread waits at a "starting gate" and they are all
 * released together, which maximises the chance of a race (just like a ticket-sale rush).
 */
public final class Concurrently {
    private Concurrently() { }

    /** Result of one task: either a value or the exception it threw. */
    public record Outcome<T>(T value, Throwable error) {
        public boolean ok() { return error == null; }
    }

    public static <T> List<Outcome<T>> run(int tasks, int threads, IntFunction<T> task) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(Math.min(tasks, threads));   // one per pool thread
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Outcome<T>>> futures = new ArrayList<>();
        for (int i = 0; i < tasks; i++) {
            final int n = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                gate.await();
                try {
                    return new Outcome<>(task.apply(n), null);
                } catch (Throwable t) {
                    return new Outcome<T>(null, t);
                }
            }));
        }
        ready.await(30, TimeUnit.SECONDS);              // wait until every pool thread is parked at the gate
        gate.countDown();                               // GO
        List<Outcome<T>> results = new ArrayList<>();
        for (Future<Outcome<T>> f : futures) {
            try {
                results.add(f.get(60, TimeUnit.SECONDS));
            } catch (ExecutionException | TimeoutException e) {
                results.add(new Outcome<>(null, e));
            }
        }
        pool.shutdown();
        return results;
    }
}
