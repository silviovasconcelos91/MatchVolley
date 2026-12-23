package vasconcelos.volleymatch.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Per-IP rate limits (429) on endpoints reachable without a JWT: the public overlay ({@code /api/v1/public/**}) and
 * the endpoints that check a password, create an account or send an email. {@code teams/{id}:addMember} is limited too,
 * although it requires a JWT: its answer tells whether a pseudo exists. {@code auth:refresh} is not limited: every
 * client calls it each time its access token expires, and its token cannot be guessed.
 * <p>
 * Routes are matched like Spring MVC does ({@link PathPattern} on the percent-decoded path), so an encoded variant
 * is counted like the route MVC resolves it to.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final RateLimiter rateLimiter;
    private final List<Rule> rules;

    public RateLimitFilter(RateLimiter rateLimiter,
                           @Value("${app.live.rate-limit-per-minute:120}") int publicLimit,
                           @Value("${app.auth.rate-limit-per-minute:10}") int authLimit,
                           @Value("${app.team.add-member-rate-limit-per-minute:10}") int addMemberLimit) {
        this.rateLimiter = rateLimiter;
        this.rules = List.of(
                new Rule("public", publicLimit, patterns("/api/v1/public/**")),
                new Rule("auth", authLimit, patterns(
                        "/api/v1/auth:login", "/api/v1/auth:register", "/api/v1/auth:resend-verification")),
                new Rule("add-member", addMemberLimit, patterns("/api/v1/teams/{id}:addMember")));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<Rule> rule = ruleFor(request);
        if (rule.isPresent()) {
            String key = rule.get().name() + "|" + clientIp(request);
            long retryAfter = rateLimiter.tryAcquire(key, rule.get().limitPerMinute());
            if (retryAfter > 0) {
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
                ErrorEnvelope.write(response, HttpStatus.TOO_MANY_REQUESTS, "Too many requests");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private Optional<Rule> ruleFor(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return Optional.empty();
        }
        PathContainer path = RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication();
        return rules.stream().filter(rule -> rule.matches(path)).findFirst();
    }

    /**
     * Behind the hosting reverse proxy, the client IP is the last X-Forwarded-For entry of the last header line
     * (appended by the proxy itself; earlier entries are client-controlled and spoofable).
     */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = null;
        for (String line : Collections.list(request.getHeaders(FORWARDED_FOR))) {
            forwarded = line;
        }
        if (forwarded != null && !forwarded.isBlank()) {
            String[] parts = forwarded.split(",");
            String last = parts[parts.length - 1].trim();
            if (!last.isEmpty()) {
                return last;
            }
        }
        return request.getRemoteAddr();
    }

    private static List<PathPattern> patterns(String... patterns) {
        return Stream.of(patterns).map(PathPatternParser.defaultInstance::parse).toList();
    }

    private record Rule(String name, int limitPerMinute, List<PathPattern> patterns) {

        private boolean matches(PathContainer path) {
            return patterns.stream().anyMatch(pattern -> pattern.matches(path));
        }
    }
}
