package com.seatsure.seat;

/** AVAILABLE -> HELD -> BOOKED.  HELD -> AVAILABLE when a hold expires or is cancelled. */
public enum SeatStatus { AVAILABLE, HELD, BOOKED }
