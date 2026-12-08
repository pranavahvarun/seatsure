package com.seatsure.common;

/** The thing existed but is no longer usable (e.g. hold expired) -> HTTP 410. */
public class GoneException extends RuntimeException {
    public GoneException(String message) { super(message); }
}
