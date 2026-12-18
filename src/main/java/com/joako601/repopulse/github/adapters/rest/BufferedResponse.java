package com.joako601.repopulse.github.adapters.rest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;

/** A response whose body is already in memory, so an interceptor can read it and still pass it on. */
record BufferedResponse(HttpStatusCode status, HttpHeaders headers, byte[] bytes) implements ClientHttpResponse {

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
