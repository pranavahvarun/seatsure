package com.seatsure.common;

import java.time.Instant;

/** The JSON body every error response uses. */
public record ApiError(int status, String error, String message, String path, Instant timestamp) { }
