package com.seatsure.common;

/** The client sent something invalid that isn't covered by bean validation -> HTTP 400. */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) { super(message); }
}
