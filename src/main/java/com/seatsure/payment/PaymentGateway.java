package com.seatsure.payment;

import java.math.BigDecimal;

/** Anything that can charge money. Real code would call Razorpay/Stripe; we use a fake. */
public interface PaymentGateway {
    /** Returns a payment reference, or throws PaymentFailedException. */
    String charge(String userId, BigDecimal amount, String idempotencyKey);
}
