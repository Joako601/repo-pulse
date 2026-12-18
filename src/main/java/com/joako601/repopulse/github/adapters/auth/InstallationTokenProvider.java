package com.joako601.repopulse.github.adapters.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.joako601.repopulse.github.GitHubApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Issues and caches installation access tokens ({@code POST /app/installations/{id}/access_tokens}).
 *
 * <p>Tokens live one hour; a cached token is reused until {@code refreshSkew} before it expires, so
 * a request never starts with a token about to lapse. A lock per installation ensures that
 * concurrent callers needing a new token trigger a single request. The cache is in memory: with
 * several instances each obtains its own tokens, which GitHub allows.
 */
public class InstallationTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(InstallationTokenProvider.class);

    private final RestClient restClient;
    private final AppJwtSigner jwtSigner;
    private final Clock clock;
    private final Duration refreshSkew;
    private final Map<Long, InstallationToken> tokens = new ConcurrentHashMap<>();
    private final Map<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

    public InstallationTokenProvider(RestClient restClient, AppJwtSigner jwtSigner, Clock clock, Duration refreshSkew) {
        this.restClient = restClient;
        this.jwtSigner = jwtSigner;
        this.clock = clock;
        this.refreshSkew = refreshSkew;
    }

    /** Returns a valid token for the installation, requesting a new one if needed. */
    public String tokenFor(long installationId) {
        InstallationToken cached = tokens.get(installationId);
        if (cached != null && cached.isUsableAt(clock.instant(), refreshSkew)) {
            return cached.value();
        }
        ReentrantLock lock = locks.computeIfAbsent(installationId, id -> new ReentrantLock());
        lock.lock();
        try {
            // Another thread may have refreshed it while this one waited for the lock.
            cached = tokens.get(installationId);
            if (cached != null && cached.isUsableAt(clock.instant(), refreshSkew)) {
                return cached.value();
            }
            InstallationToken fresh = requestToken(installationId);
            tokens.put(installationId, fresh);
            return fresh.value();
        } finally {
            lock.unlock();
        }
    }

    /** Drops a cached token, e.g. after GitHub answered 401 for it. */
    public void invalidate(long installationId) {
        tokens.remove(installationId);
    }

    private InstallationToken requestToken(long installationId) {
        AccessTokenResponse response;
        try {
            response = restClient.post()
                    .uri("/app/installations/{id}/access_tokens", installationId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtSigner.createJwt())
                    .retrieve()
                    .body(AccessTokenResponse.class);
        } catch (GitHubApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new GitHubApiException(0, "Could not obtain installation token for " + installationId, e);
        }
        if (response == null || response.token() == null || response.expiresAt() == null) {
            throw new GitHubApiException(0, "Empty installation token response for " + installationId);
        }
        log.debug("Obtained installation token for installation {} valid until {}", installationId, response.expiresAt());
        return new InstallationToken(response.token(), response.expiresAt());
    }

    record AccessTokenResponse(String token, @JsonProperty("expires_at") Instant expiresAt) {

        @Override
        public String toString() {
            return "AccessTokenResponse[token=***, expiresAt=" + expiresAt + "]";
        }
    }
}
