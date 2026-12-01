package com.doctrace.api.resource;

import java.nio.charset.StandardCharsets;
import org.jboss.resteasy.mock.MockHttpResponse;

/** A captured response whose body reads as UTF-8 text without a checked exception. */
final class TextResponse extends MockHttpResponse {

    @Override
    public String getContentAsString() {
        return new String(getOutput(), StandardCharsets.UTF_8);
    }
}
