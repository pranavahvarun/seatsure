package com.seatsure.common;

/** Thrown when something the client asked for doesn't exist -> HTTP 404. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) { super(message); }
}
