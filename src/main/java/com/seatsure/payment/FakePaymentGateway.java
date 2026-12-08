package com.seatsure.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pretends to be a payment provider: waits a little (network delay) and fails some of the time,
 * so we can test how SeatSure behaves when payments are slow or declined.
 */
@Component
public class FakePaymentGateway implements PaymentGateway {

    private final double failureRate;
    private final int minLatencyMs;
    private final int maxLatencyMs;

    public FakePaymentGateway(@Value("${seatsure.payment.failure-rate:0.0}") double failureRate,
                              @Value("${seatsure.payment.min-latency-ms:20}") int minLatencyMs,
                              @Value("${seatsure.payment.max-latency-ms:80}") int maxLatencyMs) {
        this.failureRate = failureRate;
        this.minLatencyMs = minLatencyMs;
        this.maxLatencyMs = maxLatencyMs;
    }

    @Override
    public String charge(String userId, BigDecimal amount, String idempotencyKey) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        try {
            Thread.sleep(rnd.nextInt(minLatencyMs, maxLatencyMs + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (rnd.nextDouble() < failureRate) {
            throw new PaymentFailedException("payment declined, please try again");
        }
        return "pay_" + UUID.randomUUID().toString().substring(0, 12);
    }
}
