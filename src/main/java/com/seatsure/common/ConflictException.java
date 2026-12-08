package com.seatsure.common;

/** Thrown when the request clashes with current state (e.g. seat already taken) -> HTTP 409. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) { super(message); }
}
