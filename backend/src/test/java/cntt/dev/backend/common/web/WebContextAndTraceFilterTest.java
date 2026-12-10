package cntt.dev.backend.common.web;

import cntt.dev.backend.common.response.ApiResponse;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebContextAndTraceFilterTest {

    private final ServletClientContextResolver resolver = new ServletClientContextResolver();
    private final CorrelationTraceFilter filter = new CorrelationTraceFilter();

    @Test
    void servletClientContextResolverIgnoresSpoofedForwardedHeaderAndNormalizesValues() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("0:0:0:0:0:0:0:1");
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        request.addHeader(HttpHeaders.USER_AGENT, "InstagramApp/1.0\r\nInjected-Header: evil");

        ClientContext context = resolver.resolve(request);
        assertEquals("::1", context.ipAddress());
        assertEquals("InstagramApp/1.0 Injected-Header: evil", context.userAgent());

        MockHttpServletRequest ipv4Mapped = new MockHttpServletRequest();
        ipv4Mapped.setRemoteAddr("::ffff:192.168.1.50");
        ipv4Mapped.addHeader(HttpHeaders.USER_AGENT, "A".repeat(700));

        ClientContext mapped = resolver.resolve(ipv4Mapped);
        assertEquals("192.168.1.50", mapped.ipAddress());
        assertEquals(512, mapped.userAgent().length());

        ClientContext nullContext = resolver.resolve(null);
        assertEquals(ClientContext.UNKNOWN, nullContext.ipAddress());
        assertEquals(ClientContext.UNKNOWN, nullContext.userAgent());
    }

    @Test
    void correlationTraceFilterPropagatesValidHeaderToMdcResponseAndApiResponse() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationTraceFilter.TRACE_ID_HEADER, "req-trace_01.ok");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> capturedInApiResponse = new AtomicReference<>();
        FilterChain chain = (req, res) -> capturedInApiResponse.set(ApiResponse.ok("payload").traceId());

        filter.doFilter(request, response, chain);

        assertEquals("req-trace_01.ok", response.getHeader(CorrelationTraceFilter.TRACE_ID_HEADER));
        assertEquals("req-trace_01.ok", capturedInApiResponse.get());
        assertNull(MDC.get(CorrelationTraceFilter.TRACE_ID_MDC_KEY));
    }

    @Test
    void correlationTraceFilterRejectsMaliciousTraceHeaderAndCleansMdcOnException() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationTraceFilter.TRACE_ID_HEADER, "evil\r\nlog-injection");
        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain failingChain = (req, res) -> {
            String activeTraceId = MDC.get(CorrelationTraceFilter.TRACE_ID_MDC_KEY);
            assertNotNull(UUID.fromString(activeTraceId));
            assertNotEquals("evil\r\nlog-injection", activeTraceId);
            throw new IllegalStateException("downstream failure");
        };

        assertThrows(IllegalStateException.class, () -> filter.doFilter(request, response, failingChain));
        assertNotNull(UUID.fromString(response.getHeader(CorrelationTraceFilter.TRACE_ID_HEADER)));
        assertNull(MDC.get(CorrelationTraceFilter.TRACE_ID_MDC_KEY));
    }
}
