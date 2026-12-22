package com.hungersmplink.common.api;

/** HungerNet refused a request, or couldn't be reached ({@link #status} 0). */
public final class ApiException extends Exception {

    public static final int UNREACHABLE = 0;

    private final int status;
    private final long retryAfterSeconds;

    public ApiException(int status, String message, long retryAfterSeconds) {
        super(message);
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int status() {
        return status;
    }

    /** How long to wait, for a 429. */
    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** The token was replaced or revoked. */
    public boolean tokenRefused() {
        return status == 401 || status == 403;
    }
}
