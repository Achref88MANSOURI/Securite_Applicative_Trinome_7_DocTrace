package com.doctrace.core.id;

import com.doctrace.core.error.InvalidInputException;
import java.util.regex.Pattern;

/**
 * Identity of a user: the subject ("sub") of a verified token. It is only ever taken
 * from the server-side security context, never from a request body (SR-04).
 */
public record UserId(String value) {

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9._:@-]{1,255}");

    public UserId {
        if (value == null || !ALLOWED.matcher(value).matches()) {
            throw new InvalidInputException("userId must be 1-255 characters from [A-Za-z0-9._:@-]");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
