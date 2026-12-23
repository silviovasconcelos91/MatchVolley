package vasconcelos.volleymatch.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vasconcelos.volleymatch.exception.PayloadTooLargeException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Caps every request body at 1 MB (413). The live payloads are the largest legitimate ones; elsewhere, and first on
 * the unauthenticated auth endpoints, a larger body could only exhaust memory.
 * Rejects early on Content-Length and guards chunked bodies by counting bytes while they are read.
 * Multipart bodies, which no endpoint uses, are refused (415): the container parses them without going through the
 * counted stream.
 */
@Component
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    static final long MAX_BYTES = 1024L * 1024L;
    private static final String TOO_LARGE_MESSAGE = "Request body exceeds 1 MB";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String contentType = request.getContentType();
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            ErrorEnvelope.write(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Multipart requests are not supported");
            return;
        }
        if (request.getContentLengthLong() > MAX_BYTES) {
            ErrorEnvelope.write(response, HttpStatus.CONTENT_TOO_LARGE, TOO_LARGE_MESSAGE);
            return;
        }
        filterChain.doFilter(new LimitedRequest(request), response);
    }

    /**
     * Exposes a single byte counter for the whole request: the stream is created once, and the reader
     * decodes that same stream, so neither a second {@code getInputStream()} nor {@code getReader()} resets it.
     */
    private static final class LimitedRequest extends HttpServletRequestWrapper {

        private LimitedInputStream stream;
        private BufferedReader reader;

        private LimitedRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new LimitedInputStream(super.getInputStream());
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                String encoding = getCharacterEncoding();
                Charset charset = encoding != null ? Charset.forName(encoding) : StandardCharsets.UTF_8;
                reader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return reader;
        }
    }

    private static final class LimitedInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private long total;

        private LimitedInputStream(ServletInputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = delegate.read(buf, off, len);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        private void count(int n) {
            total += n;
            if (total > MAX_BYTES) {
                throw new PayloadTooLargeException(TOO_LARGE_MESSAGE);
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            delegate.setReadListener(listener);
        }
    }
}
