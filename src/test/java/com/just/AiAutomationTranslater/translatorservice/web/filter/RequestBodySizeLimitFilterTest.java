package com.just.AiAutomationTranslater.translatorservice.web.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class RequestBodySizeLimitFilterTest {

    private final RequestBodySizeLimitFilter filter = new RequestBodySizeLimitFilter(errorResponses());

    private static ApiErrorResponseFactory errorResponses() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("languages.messages");
        messages.setDefaultEncoding("UTF-8");
        return new ApiErrorResponseFactory(new ObjectMapper(), messages);
    }

    @Test
    void oversizedKnownLengthBodyIsRejectedBeforeDispatch() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContent(new byte[RequestBodySizeLimitFilter.MAX_REQUEST_BODY_BYTES + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] dispatched = {false};

        filter.doFilter(request, response, (wrappedRequest, wrappedResponse) -> dispatched[0] = true);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(dispatched[0]).isFalse();
    }

    @Test
    void chunkedOversizedBodyIsRejectedBeforeDispatch() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest() {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setMethod("POST");
        request.setContent(new byte[RequestBodySizeLimitFilter.MAX_REQUEST_BODY_BYTES + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] dispatched = {false};

        filter.doFilter(request, response, (wrappedRequest, wrappedResponse) -> dispatched[0] = true);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(dispatched[0]).isFalse();
    }

    @Test
    void acceptedBodyIsReplayableForMvcBinding() throws Exception {
        byte[] body = "{\"text\":\"hello\"}".getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setContent(body);
        MockHttpServletResponse response = new MockHttpServletResponse();
        byte[][] received = new byte[1][];

        FilterChain chain = (wrappedRequest, wrappedResponse) ->
                received[0] = wrappedRequest.getInputStream().readAllBytes();
        filter.doFilter(request, response, chain);

        assertThat(received[0]).isEqualTo(body);
        assertThat(response.getStatus()).isEqualTo(200);
    }
}
