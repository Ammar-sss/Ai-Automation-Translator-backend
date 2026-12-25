package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiPaths;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrencyBulkheadFilterTest {

    private ConcurrencyBulkheadFilter bulkheadFilter() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("languages.messages");
        messages.setDefaultEncoding("UTF-8");
        ApiErrorResponseFactory errorResponses = new ApiErrorResponseFactory(new ObjectMapper(), messages);
        return new ConcurrencyBulkheadFilter(errorResponses, 1, 1, 1, 0);
    }

    @Test
    void saturatedTranslationBulkheadRejectsImmediatelyAndReleasesPermit() throws Exception {
        ConcurrencyBulkheadFilter filter = bulkheadFilter();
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

    @Test
    void passwordResetRoutesShareTheAuthHashBulkhead() throws Exception {
        ConcurrencyBulkheadFilter filter = bulkheadFilter();
        MockHttpServletResponse nestedResponse = new MockHttpServletResponse();

        filter.doFilter(request(ApiPaths.Auth.PASSWORD_FORGOT), new MockHttpServletResponse(),
                (request, response) -> filter.doFilter(
                        request(ApiPaths.Auth.PASSWORD_RESET), nestedResponse, (innerRequest, innerResponse) -> { }));

        assertThat(nestedResponse.getStatus()).isEqualTo(503);
    }

    @Test
    void authenticatedPasswordChangeSharesTheAuthHashBulkhead() throws Exception {
        ConcurrencyBulkheadFilter filter = bulkheadFilter();
        MockHttpServletResponse nestedResponse = new MockHttpServletResponse();

        filter.doFilter(request(ApiPaths.Users.ME_PASSWORD), new MockHttpServletResponse(),
                (request, response) -> filter.doFilter(
                        request(ApiPaths.Auth.PASSWORD_RESET), nestedResponse, (innerRequest, innerResponse) -> { }));

        assertThat(nestedResponse.getStatus()).isEqualTo(503);
    }

    private MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath(path);
        return request;
    }

    private MockHttpServletRequest translationRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServletPath(ApiPaths.TRANSLATE);
        return request;
    }
}
