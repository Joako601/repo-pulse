package com.joako601.repopulse.shared.security;

import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Clients allowed to use the REST API ({@code app.api.*}, env {@code API_KEYS}). Only hashes are
 * configured, so reading the configuration does not give access to the API.
 *
 * @param keys one {@code name:sha256} per client, the hash being that of the client's key in hexadecimal
 */
@ConfigurationProperties("app.api")
record ApiKeyProperties(List<String> keys) {

    private static final Pattern KEY = Pattern.compile("([A-Za-z0-9_-]{1,50}):([0-9a-fA-F]{64})");

    ApiKeyProperties {
        keys = keys == null ? List.of() : List.copyOf(keys);
    }

    /** Hashes by client name. Invalid entries are reported by position: they could contain a real key. */
    Map<String, byte[]> hashesByClient() {
        Map<String, byte[]> hashes = new LinkedHashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            Matcher matcher = KEY.matcher(keys.get(i).strip());
            if (!matcher.matches()) {
                throw new IllegalArgumentException("API key #" + (i + 1) + " must have the form name:sha256-in-hexadecimal");
            }
            if (hashes.put(matcher.group(1), HexFormat.of().parseHex(matcher.group(2))) != null) {
                throw new IllegalArgumentException("API key #" + (i + 1) + " repeats the name of another one");
            }
        }
        return hashes;
    }

    @Override
    public String toString() {
        return "ApiKeyProperties[" + keys.size() + " keys]";
    }
}
