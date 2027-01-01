package com.bikash.LinkSnap.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class PublicRequestRateLimitFilterTests {

    @Test
    void publicAuthAndRedirectsHaveSeparateLimitsAndIgnoreForwardedClientHeaders() throws Exception {
        Clock time = Clock.fixed(Instant.parse("2027-01-01T12:00:30Z"), ZoneOffset.UTC);
        var filter = new PublicRequestRateLimitFilter(1, 1, time);

        assertThat(send(filter, "POST", "/auth/login", "192.0.2.1", "203.0.113.1").getStatus()).isEqualTo(200);
        var limited = send(filter, "POST", "/auth/refresh", "192.0.2.1", "203.0.113.2");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("30");
        assertThat(send(filter, "GET", "/example", "192.0.2.1", null).getStatus()).isEqualTo(200);
        assertThat(send(filter, "GET", "/another", "192.0.2.1", null).getStatus()).isEqualTo(429);
        assertThat(send(filter, "GET", "/another", "192.0.2.2", null).getStatus()).isEqualTo(200);
        assertThat(send(filter, "GET", "/actuator/health", "192.0.2.1", null).getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse send(PublicRequestRateLimitFilter filter, String method, String path,
                                         String address, String forwarded) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setRemoteAddr(address);
        if (forwarded != null) {
            request.addHeader("X-Forwarded-For", forwarded);
        }
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
