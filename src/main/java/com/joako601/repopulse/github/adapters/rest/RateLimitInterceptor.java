package com.joako601.repopulse.github.adapters.rest;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Reads GitHub's rate-limit headers from every response, exposes the remaining quota as the gauge
 * {@code github.ratelimit.remaining} (per resource: core, graphql, ...) and logs a warning when it
 * drops below the configured share of the limit, at most once per reset window.
 */
public final class RateLimitInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

    private final double warnRatio;
    private final MeterRegistry meterRegistry;
    private final Map<String, AtomicLong> remainingByResource = new ConcurrentHashMap<>();
    private final Map<String, Long> warnedForReset = new ConcurrentHashMap<>();

    public RateLimitInterceptor(double warnRatio, MeterRegistry meterRegistry) {
        this.warnRatio = warnRatio;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        record(response.getHeaders());
        return response;
    }

    void record(HttpHeaders headers) {
        Long limit = parse(headers.getFirst(RateLimitHeaders.LIMIT));
        Long remaining = parse(headers.getFirst(RateLimitHeaders.REMAINING));
        if (limit == null || remaining == null || limit <= 0) {
            return; // e.g. 304 responses or endpoints without rate-limit headers
        }
        String resource = headers.getFirst(RateLimitHeaders.RESOURCE);
        String key = resource == null ? "core" : resource;
        gauge(key).set(remaining);

        Long reset = parse(headers.getFirst(RateLimitHeaders.RESET));
        if ((double) remaining / limit < warnRatio && shouldWarn(key, reset)) {
            log.warn("GitHub rate limit low for resource '{}': {}/{} requests remaining, resets at {}",
                    key, remaining, limit, reset == null ? "unknown" : Instant.ofEpochSecond(reset));
        }
    }

    private boolean shouldWarn(String resource, Long reset) {
        long window = reset == null ? -1 : reset;
        Long previous = warnedForReset.put(resource, window);
        return previous == null || previous != window;
    }

    private AtomicLong gauge(String resource) {
        return remainingByResource.computeIfAbsent(resource, r -> {
            AtomicLong value = new AtomicLong();
            Gauge.builder("github.ratelimit.remaining", value, AtomicLong::get)
                    .description("Requests remaining in the current GitHub rate-limit window")
                    .tag("resource", r)
                    .register(meterRegistry);
            return value;
        });
    }

    private static Long parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
