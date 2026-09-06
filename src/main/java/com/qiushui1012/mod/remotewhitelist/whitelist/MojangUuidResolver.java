package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves player names to uuids through Mojang's public session API
 * ({@code https://api.mojang.com/profiles/minecraft}). Responses are cached in memory
 * (and re-used for the lifetime of the server) to keep requests low; names that Mojang
 * does not know are cached as absent to avoid hammering the endpoint on every refresh.
 */
public final class MojangUuidResolver {

    private static final Logger LOGGER = LoggerFactory.getLogger(MojangUuidResolver.class);

    /** Mojang accepts at most 10 names per request. */
    private static final int BATCH_SIZE = 10;
    private static final URI PROFILES_ENDPOINT = URI.create("https://api.mojang.com/profiles/minecraft");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient http;
    private final Map<String, UUID> cache = new ConcurrentHashMap<>();
    private final Map<String, Boolean> absent = new ConcurrentHashMap<>();

    public MojangUuidResolver() {
        this(HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build());
    }

    MojangUuidResolver(HttpClient http) {
        this.http = http;
    }

    /**
     * Resolves the given names, batching the requests. Returns a map of the names that
     * could be resolved. Names that could not be resolved (or for which Mojang returned
     * no profile) are absent from the result.
     */
    public Map<String, UUID> resolve(List<String> names) {
        Map<String, UUID> result = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (String name : names) {
            UUID cached = cache.get(name);
            if (cached != null) {
                result.put(name, cached);
            } else if (absent.containsKey(name)) {
                // known absent; leave out of the result
            } else {
                missing.add(name);
            }
        }
        for (int i = 0; i < missing.size(); i += BATCH_SIZE) {
            List<String> batch = missing.subList(i, Math.min(i + BATCH_SIZE, missing.size()));
            queryBatch(batch, result);
        }
        return result;
    }

    private void queryBatch(List<String> batch, Map<String, UUID> result) {
        if (batch.isEmpty()) {
            return;
        }
        JsonArray body = new JsonArray();
        for (String name : batch) {
            body.add(name.toLowerCase(Locale.ROOT));
        }
        HttpRequest request = HttpRequest.newBuilder(PROFILES_ENDPOINT)
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build();
        final HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            LOGGER.warn("Failed to reach Mojang uuid service for {}: {}", batch, e.toString());
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Interrupted while resolving uuids for {}", batch);
            return;
        }
        if (response.statusCode() != 200) {
            LOGGER.warn("Mojang uuid service answered HTTP {} for {} names", response.statusCode(), batch.size());
            return;
        }
        parseProfiles(response.body(), result);
    }

    private void parseProfiles(String body, Map<String, UUID> result) {
        final JsonElement parsed;
        try {
            parsed = JsonParser.parseString(body);
        } catch (JsonParseException e) {
            LOGGER.warn("Mojang uuid service returned malformed JSON", e);
            return;
        }
        if (!parsed.isJsonArray()) {
            LOGGER.warn("Mojang uuid service returned an unexpected payload (not an array)");
            return;
        }
        for (JsonElement element : parsed.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject profile = element.getAsJsonObject();
            JsonElement nameElement = profile.get("name");
            JsonElement idElement = profile.get("id");
            if (nameElement == null || idElement == null
                || !nameElement.isJsonPrimitive() || !idElement.isJsonPrimitive()) {
                continue;
            }
            UUID uuid = Uuids.tryParse(idElement.getAsString());
            if (uuid == null) {
                continue;
            }
            cache.put(nameElement.getAsString(), uuid);
            result.put(nameElement.getAsString(), uuid);
        }
    }

    /** Records a name that could not be resolved so it is not re-queried. */
    public void markAbsent(String name) {
        absent.put(name, Boolean.TRUE);
    }
}
