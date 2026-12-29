package com.bookstore.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * OpenAI-compatible embeddings client (Databricks serving-endpoints by default,
 * model databricks-qwen3-embedding-0-6b). The token is read ONLY from the
 * DATABRICKS_TOKEN / BOOKSTORE_AI_API_KEY environment variables via
 * application.yml; with no token (or embedding disabled) {@link #enabled()}
 * is false and NO external request is ever made — retrieval stays keyword-only.
 * The token value is never logged.
 */
@Component
public class EmbeddingClient {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final boolean embeddingEnabled;
    private final Duration timeout;

    @Autowired
    public EmbeddingClient(
            ObjectMapper objectMapper,
            @Value("${bookstore.ai.api-key:}") String apiKey,
            @Value("${bookstore.ai.base-url:https://dbc-7c264d2e-23d6.cloud.databricks.com/serving-endpoints}") String baseUrl,
            @Value("${bookstore.ai.embedding-model:databricks-qwen3-embedding-0-6b}") String model,
            @Value("${bookstore.ai.embedding-enabled:true}") boolean embeddingEnabled,
            @Value("${bookstore.ai.timeout-seconds:10}") long timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.embeddingEnabled = embeddingEnabled;
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(timeout).build();
    }

    /** Test constructor with an injected (mock) HttpClient — no real network. */
    EmbeddingClient(ObjectMapper objectMapper, String apiKey, String baseUrl, String model,
                    boolean embeddingEnabled, long timeoutSeconds, HttpClient httpClient) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.embeddingEnabled = embeddingEnabled;
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.httpClient = httpClient;
    }

    public boolean enabled() {
        return embeddingEnabled && !apiKey.isEmpty() && !baseUrl.isEmpty();
    }

    /**
     * Embeds texts in one request. Returns one vector per input, or an empty
     * list on any failure / when disabled (callers fall back to keyword search).
     */
    public List<double[]> embed(List<String> texts) {
        if (!enabled() || texts == null || texts.isEmpty()) {
            return List.of();
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of("model", model, "input", texts));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/embeddings"))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Embedding request failed with status {}, keyword retrieval only", response.statusCode());
                return List.of();
            }
            JsonNode data = objectMapper.readTree(response.body()).path("data");
            if (!data.isArray() || data.size() != texts.size()) {
                log.warn("Embedding response shape unexpected, keyword retrieval only");
                return List.of();
            }
            // Respect the index field when present; otherwise keep response order.
            double[][] vectors = new double[texts.size()][];
            for (int i = 0; i < data.size(); i++) {
                JsonNode item = data.get(i);
                int index = item.hasNonNull("index") ? item.path("index").asInt(i) : i;
                if (index < 0 || index >= vectors.length) index = i;
                JsonNode embedding = item.path("embedding");
                double[] vector = new double[embedding.size()];
                for (int j = 0; j < embedding.size(); j++) {
                    vector[j] = embedding.get(j).asDouble();
                }
                vectors[index] = vector;
            }
            List<double[]> result = new ArrayList<>(vectors.length);
            for (double[] vector : vectors) {
                if (vector == null || vector.length == 0) return List.of();
                result.add(vector);
            }
            return result;
        } catch (Exception e) {
            log.warn("Embedding request error, keyword retrieval only: {}", e.getMessage());
            return List.of();
        }
    }

    /** Cosine similarity in [-1, 1]; 0 for empty / mismatched / zero vectors. */
    public static double cosine(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return 0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
