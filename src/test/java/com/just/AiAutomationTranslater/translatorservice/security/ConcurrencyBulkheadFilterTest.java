package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrencyBulkheadFilterTest {

    @Test
    void saturatedTranslationBulkheadRejectsImmediatelyAndReleasesPermit() throws Exception {
        ConcurrencyBulkheadFilter filter = new ConcurrencyBulkheadFilter(
                new ObjectMapper(), 1, 1, 1, 0);
        MockHttpServletResponse firstResponse = new MockHttpServletResponse();
        MockHttpServletResponse rejectedResponse = new MockHttpServletResponse();
        boolean[] rejectedRequestDispatched = {false};

        filter.doFilter(translationRequest(), firstResponse, (firstRequest, firstFilterResponse) ->
                filter.doFilter(
                        translationRequest(),
                        rejectedResponse,
                        (request, response) ->
                                rejectedRequestDispatched[0] = true));

        assertThat(firstResponse.getStatus()).isEqualTo(200);
        assertThat(rejectedResponse.getStatus()).isEqualTo(503);
        assertThat(rejectedResponse.getContentType()).isEqualTo("application/json");
        assertThat(rejectedResponse.getHeader("Retry-After")).isEqualTo("2");
        assertThat(rejectedRequestDispatched[0]).isFalse();

        MockHttpServletResponse afterReleaseResponse = new MockHttpServletResponse();
        filter.doFilter(translationRequest(), afterReleaseResponse, (request, response) -> { });
        assertThat(afterReleaseResponse.getStatus()).isEqualTo(200);
    }

    private MockHttpServletRequest translationRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath("/api/v1/translate");
        return request;
    }
}
