package com.seatsure.payment;

/** The (simulated) payment gateway declined the charge -> HTTP 402. */
public class PaymentFailedException extends RuntimeException {
    public PaymentFailedException(String message) { super(message); }
}
