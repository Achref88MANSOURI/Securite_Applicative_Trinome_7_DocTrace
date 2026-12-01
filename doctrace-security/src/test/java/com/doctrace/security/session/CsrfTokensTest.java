package com.doctrace.security.session;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class CsrfTokensTest {
    @Test void issuedTokensAreUnpredictableShapedAndUniqueInSample() {
        var tokens = new HashSet<String>();
        for (int i = 0; i < 100; i++) {
            String token = CsrfTokens.generate();
            assertEquals(43, token.length());
            assertTrue(tokens.add(token));
            assertTrue(CsrfTokens.matches(token, token));
        }
    }
    @Test void missingAlteredOrMalformedTokensFail() {
        String token = CsrfTokens.generate();
        assertFalse(CsrfTokens.matches(token, null));
        assertFalse(CsrfTokens.matches(null, token));
        assertFalse(CsrfTokens.matches(token, "bad"));
        assertFalse(CsrfTokens.matches(token, token.substring(0, 42) + (token.charAt(42) == 'A' ? 'B' : 'A')));
    }
}
