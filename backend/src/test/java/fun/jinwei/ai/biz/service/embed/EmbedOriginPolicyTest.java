package fun.jinwei.ai.biz.service.embed;

import fun.jinwei.ai.biz.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbedOriginPolicyTest {

    @Test
    void emptyWhitelistAllowsAnyOrigin() {
        assertTrue(EmbedOriginPolicy.isAllowed(null, "https://any.example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed("  ", "http://localhost:3000"));
        assertTrue(EmbedOriginPolicy.isAllowed("*", "https://any.example.com"));
    }

    @Test
    void exactOriginMustMatchSchemeAndDefaultPort() {
        assertTrue(EmbedOriginPolicy.isAllowed("https://app.example.com", "https://app.example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed("https://app.example.com", "https://app.example.com:443"));
        assertFalse(EmbedOriginPolicy.isAllowed("https://app.example.com", "http://app.example.com"));
        assertFalse(EmbedOriginPolicy.isAllowed("https://app.example.com", "https://app.example.com:8443"));
    }

    @Test
    void bareHostMatchesAnySchemeAndPort() {
        assertTrue(EmbedOriginPolicy.isAllowed("app.example.com", "http://app.example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed("app.example.com", "https://app.example.com:8443"));
        assertTrue(EmbedOriginPolicy.isAllowed("localhost:3000", "http://localhost:3000"));
        assertFalse(EmbedOriginPolicy.isAllowed("localhost:3000", "http://localhost:5173"));
    }

    @Test
    void wildcardSubdomainMatchesApexAndChildren() {
        assertTrue(EmbedOriginPolicy.isAllowed("*.example.com", "https://example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed("*.example.com", "https://app.example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed("*.example.com", "http://deep.app.example.com:8080"));
        assertFalse(EmbedOriginPolicy.isAllowed("*.example.com", "https://evil-example.com"));
        assertFalse(EmbedOriginPolicy.isAllowed("*.example.com", "https://example.com.evil.io"));
    }

    @Test
    void multipleRulesAreOrCombined() {
        String rules = "https://a.example.com, https://b.example.com\nhttp://localhost:3000";
        assertTrue(EmbedOriginPolicy.isAllowed(rules, "https://b.example.com"));
        assertTrue(EmbedOriginPolicy.isAllowed(rules, "http://localhost:3000"));
        assertFalse(EmbedOriginPolicy.isAllowed(rules, "https://c.example.com"));
    }

    @Test
    void invalidOriginIsRejectedWhenWhitelistPresent() {
        assertFalse(EmbedOriginPolicy.isAllowed("https://a.example.com", null));
        assertFalse(EmbedOriginPolicy.isAllowed("https://a.example.com", "null"));
        assertFalse(EmbedOriginPolicy.isAllowed("https://a.example.com", "chrome-extension://abcdef"));
    }

    @Test
    void invalidRulesAreRejected() {
        assertFalse(EmbedOriginPolicy.isValidRule("https://a.example.com/path"));
        assertFalse(EmbedOriginPolicy.isValidRule("a.example.com:99999"));
        assertFalse(EmbedOriginPolicy.isValidRule("ftp://a.example.com"));
        assertFalse(EmbedOriginPolicy.isValidRule("exa mple.com"));
        assertThrows(BizException.class, () -> EmbedOriginPolicy.normalizeInput("https://a.example.com/x"));
    }

    @Test
    void normalizeInputDeduplicatesAndLowercases() {
        assertEquals("https://a.example.com,app.example.com",
                EmbedOriginPolicy.normalizeInput(" HTTPS://A.EXAMPLE.COM , app.example.com; https://a.example.com "));
        assertEquals("*", EmbedOriginPolicy.normalizeInput("*, app.example.com"));
        assertNull(EmbedOriginPolicy.normalizeInput("  "));
    }

    @Test
    void frameAncestorsFollowsWhitelist() {
        assertEquals("frame-ancestors *", EmbedOriginPolicy.frameAncestors(null));
        assertEquals("frame-ancestors *", EmbedOriginPolicy.frameAncestors("*"));
        assertEquals("frame-ancestors 'self' https://app.example.com",
                EmbedOriginPolicy.frameAncestors("https://app.example.com"));
        assertEquals("frame-ancestors 'self' https://*.example.com http://*.example.com",
                EmbedOriginPolicy.frameAncestors("*.example.com"));
        assertEquals("frame-ancestors 'self' https://localhost:3000 http://localhost:3000",
                EmbedOriginPolicy.frameAncestors("localhost:3000"));
    }
}
