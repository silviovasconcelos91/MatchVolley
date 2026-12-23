package vasconcelos.volleymatch;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vasconcelos.volleymatch.config.RequestSizeLimitFilter;
import vasconcelos.volleymatch.exception.PayloadTooLargeException;

import java.io.BufferedReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestSizeLimitFilterTest {

    private static final int ONE_MEGABYTE = 1024 * 1024;

    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter();

    @Test
    void should_return413_envelope_without_calling_chain_when_content_length_exceeds_one_megabyte() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/matches/m1/live-stats");
        request.setContent(new byte[ONE_MEGABYTE + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo("{\"data\":null,\"message\":\"Request body exceeds 1 MB\",\"status\":413}");
        assertThat(chain.getRequest()).isNull();
    }

    /** The container parses multipart parts itself: they would never reach the counted stream. */
    @Test
    void should_return415_without_calling_chain_when_body_is_multipart() throws Exception {
        MockHttpServletRequest request = new ChunkedRequest("POST", "/api/v1/auth:refresh");
        request.setContentType("Multipart/form-data; boundary=x");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(415);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void should_pass_request_through_when_content_length_is_exactly_one_megabyte() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/matches/m1/live-stats");
        request.setContent(new byte[ONE_MEGABYTE]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(((HttpServletRequest) chain.getRequest()).getInputStream().readAllBytes()).hasSize(ONE_MEGABYTE);
    }

    @Test
    void should_throw_payload_too_large_when_chunked_body_read_exceeds_one_megabyte() throws Exception {
        MockHttpServletRequest request = new ChunkedRequest("POST", "/api/v1/matches/m1/live-stats");
        request.setContent(new byte[ONE_MEGABYTE + 1]);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        ServletInputStream body = ((HttpServletRequest) chain.getRequest()).getInputStream();

        assertThatThrownBy(body::readAllBytes)
                .isInstanceOf(PayloadTooLargeException.class)
                .hasMessage("Request body exceeds 1 MB");
    }

    @Test
    void should_throw_payload_too_large_when_chunked_body_read_through_reader_exceeds_one_megabyte() throws Exception {
        MockHttpServletRequest request = new ChunkedRequest("POST", "/api/v1/matches/m1/live-stats");
        request.setContent(new byte[ONE_MEGABYTE + 1]);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        BufferedReader reader = ((HttpServletRequest) chain.getRequest()).getReader();

        assertThatThrownBy(() -> reader.transferTo(Writer.nullWriter()))
                .isInstanceOf(PayloadTooLargeException.class)
                .hasMessage("Request body exceeds 1 MB");
    }

    @Test
    void should_keep_counting_across_calls_when_input_stream_is_requested_twice() throws Exception {
        MockHttpServletRequest request = new ChunkedRequest("POST", "/api/v1/matches/m1/live-stats");
        request.setContent(new byte[ONE_MEGABYTE + 1]);
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        HttpServletRequest wrapped = (HttpServletRequest) chain.getRequest();
        assertThat(wrapped.getInputStream().readNBytes(ONE_MEGABYTE / 2)).hasSize(ONE_MEGABYTE / 2);
        ServletInputStream second = wrapped.getInputStream();

        assertThatThrownBy(second::readAllBytes)
                .isInstanceOf(PayloadTooLargeException.class);
    }

    /** Request whose Content-Length is unknown, as with Transfer-Encoding: chunked. */
    private static final class ChunkedRequest extends MockHttpServletRequest {
        private ChunkedRequest(String method, String uri) {
            super(method, uri);
        }

        @Override
        public long getContentLengthLong() {
            return -1;
        }

        @Override
        public int getContentLength() {
            return -1;
        }
    }
}
