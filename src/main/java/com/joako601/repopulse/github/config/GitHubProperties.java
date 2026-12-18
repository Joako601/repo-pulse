package com.joako601.repopulse.github.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * GitHub App settings ({@code app.github.*}).
 *
 * @param appId              App ID or Client ID, used as the JWT issuer (env {@code GITHUB_APP_ID})
 * @param privateKey         PEM content of the App's private key (env {@code GITHUB_APP_PRIVATE_KEY})
 * @param privateKeyPath     alternatively, path to the PEM file (env {@code GITHUB_APP_PRIVATE_KEY_PATH})
 * @param apiUrl             REST API base URL; override for GitHub Enterprise or tests
 * @param graphqlUrl         GraphQL endpoint
 * @param apiVersion         value of the {@code X-GitHub-Api-Version} header
 * @param userAgent          GitHub requires a User-Agent on every request
 * @param tokenRefreshSkew   renew installation tokens this long before they expire
 * @param rateLimitWarnRatio log a warning when remaining/limit drops below this ratio
 * @param etagCacheSize      maximum number of GET responses kept for conditional requests
 */
@Validated
@ConfigurationProperties("app.github")
public record GitHubProperties(
        @NotBlank String appId,
        String privateKey,
        String privateKeyPath,
        @NotNull @DefaultValue("https://api.github.com") URI apiUrl,
        @NotNull @DefaultValue("https://api.github.com/graphql") URI graphqlUrl,
        @NotBlank @DefaultValue("2026-03-10") String apiVersion,
        @NotBlank String userAgent,
        @NotNull @DefaultValue("5m") Duration tokenRefreshSkew,
        @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.1") double rateLimitWarnRatio,
        @Min(0) @DefaultValue("1000") int etagCacheSize) {

    @AssertTrue(message = "Exactly one of app.github.private-key or app.github.private-key-path must be set")
    public boolean isPrivateKeyConfigured() {
        return StringUtils.hasText(privateKey) ^ StringUtils.hasText(privateKeyPath);
    }

    @Override
    public String toString() {
        return "GitHubProperties[appId=%s, privateKey=%s, privateKeyPath=%s, apiUrl=%s, apiVersion=%s]"
                .formatted(appId, privateKey == null ? null : "***", privateKeyPath, apiUrl, apiVersion);
    }
}
