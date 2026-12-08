package com.seatsure.payment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Plain unit test: no Spring, no database. */
class FakePaymentGatewayTest {

    @Test
    void alwaysSucceedsWhenFailureRateIsZero() {
        FakePaymentGateway gw = new FakePaymentGateway(0.0, 0, 1);
        assertThat(gw.charge("u", BigDecimal.TEN, "k")).startsWith("pay_");
    }

    @Test
    void alwaysFailsWhenFailureRateIsOne() {
        FakePaymentGateway gw = new FakePaymentGateway(1.0, 0, 1);
        assertThatThrownBy(() -> gw.charge("u", BigDecimal.TEN, "k")).isInstanceOf(PaymentFailedException.class);
    }
}
