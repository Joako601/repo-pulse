package com.joako601.repopulse.github.adapters.rest;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Conditional GETs: remembers the {@code ETag} and body of successful GET responses and sends
 * {@code If-None-Match} on the next identical request. When GitHub answers {@code 304 Not Modified}
 * (which does not count against the rate limit) the cached body is returned as a normal 200.
 *
 * <p>Entries are keyed by installation and URL, so installations never see each other's data. The
 * cache is a bounded LRU; bodies larger than {@link #MAX_BODY_BYTES} are not cached.
 */
public final class ConditionalRequestInterceptor implements ClientHttpRequestInterceptor {

    /** Request attribute carrying the installation id the call is made for. */
    public static final String INSTALLATION_ATTRIBUTE = "github.installationId";
    static final int MAX_BODY_BYTES = 1024 * 1024;

    private final Map<String, CachedResponse> cache;
    private final MeterRegistry meterRegistry;

    public ConditionalRequestInterceptor(int maxEntries, MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.cache = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedResponse> eldest) {
                return size() > maxEntries;
            }
        };
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (request.getMethod() != HttpMethod.GET) {
            return execution.execute(request, body);
        }
        String key = request.getAttributes().get(INSTALLATION_ATTRIBUTE) + " " + request.getURI();
        CachedResponse cached = get(key);
        if (cached != null) {
            request.getHeaders().setIfNoneMatch(cached.etag());
        }

        ClientHttpResponse response = execution.execute(request, body);

        if (cached != null && response.getStatusCode().value() == HttpStatus.NOT_MODIFIED.value()) {
            response.close();
            count("hit");
            return cached.toResponse();
        }
        String etag = response.getHeaders().getETag();
        if (response.getStatusCode().value() != HttpStatus.OK.value() || etag == null) {
            return response;
        }
        // Buffer the body once: it is both cached and handed to the caller.
        byte[] bytes;
        try (InputStream in = response.getBody()) {
            bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                bytes = concat(bytes, in.readAllBytes());
                return new BufferedResponse(response.getStatusCode(), response.getHeaders(), bytes);
            }
        } finally {
            response.close();
        }
        var fresh = new CachedResponse(etag, copyOf(response.getHeaders()), bytes);
        put(key, fresh);
        count("miss");
        return fresh.toResponse();
    }

    private synchronized CachedResponse get(String key) {
        return cache.get(key);
    }

    private synchronized void put(String key, CachedResponse value) {
        cache.put(key, value);
    }

    private void count(String result) {
        meterRegistry.counter("github.etag.requests", "result", result).increment();
    }

    private static HttpHeaders copyOf(HttpHeaders headers) {
        HttpHeaders copy = new HttpHeaders();
        copy.addAll(headers);
        return HttpHeaders.readOnlyHttpHeaders(copy);
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] result = new byte[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    private record CachedResponse(String etag, HttpHeaders headers, byte[] body) {
        ClientHttpResponse toResponse() {
            return new BufferedResponse(HttpStatus.OK, headers, body);
        }
    }

    /** A fully buffered response, replayable from the cache. */
    private record BufferedResponse(HttpStatusCode status, HttpHeaders headers, byte[] bytes)
            implements ClientHttpResponse {

        @Override
        public HttpStatusCode getStatusCode() {
            return status;
        }

        @Override
        public String getStatusText() {
            return status instanceof HttpStatus known ? known.getReasonPhrase() : "";
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public void close() {
            // nothing to release
        }
    }
}
