package com.doctrace.api.web;

import com.doctrace.core.error.InvalidInputException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Reads a request body with a hard limit (SR-05, spec 5.6). A declared Content-Length over
 * the limit is refused before reading; otherwise at most limit + 1 bytes are read, so a body
 * that lies about its length is refused too.
 */
public final class BoundedBody {

    private BoundedBody() {
    }

    public static byte[] read(InputStream body, Long declaredLength, long limit) {
        if (declaredLength != null && declaredLength > limit) {
            throw new PayloadTooLargeException();
        }
        if (body == null) {
            throw new InvalidInputException("a request body is required");
        }
        byte[] bytes;
        try {
            bytes = body.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limit + 1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (bytes.length > limit) {
            throw new PayloadTooLargeException();
        }
        if (bytes.length == 0) {
            throw new InvalidInputException("a request body is required");
        }
        return bytes;
    }
}
