package com.seatsure.hold;

/** ACTIVE -> CONFIRMED (paid) | EXPIRED (timer ran out) | CANCELLED (user let go). */
public enum HoldStatus { ACTIVE, CONFIRMED, EXPIRED, CANCELLED }
