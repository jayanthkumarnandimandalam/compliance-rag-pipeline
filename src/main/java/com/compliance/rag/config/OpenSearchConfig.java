package com.compliance.rag.config;

import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpHost;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URISyntaxException;

/**
 * OpenSearch client configuration.
 * 
 * Only activated when rag.vector-store.type=opensearch (prod profile).
 * 
 * AUTHENTICATION OPTIONS:
 * 1. IAM-based (recommended for AWS) — uses SigV4 signing
 * 2. Basic auth (username/password) — for local/dev OpenSearch
 * 3. API key — for managed services
 * 
 * For AWS OpenSearch Service, IAM is the standard.
 * The DefaultCredentialsProvider handles this automatically.
 * 
 * CONNECTION POOLING:
 * - We configure a connection pool to reuse HTTP connections
 * - Avoids TCP handshake overhead on every request
 * - Critical for bulk indexing performance
 */
@Configuration
@ConditionalOnProperty(name = "rag.vector-store.type", havingValue = "opensearch")
public class OpenSearchConfig {

    private static final Logger log = LoggerFactory.getLogger(OpenSearchConfig.class);

    @Value("${opensearch.endpoint}")
    private String endpoint;

    @Value("${opensearch.region}")
    private String region;

    /**
     * Creates the OpenSearch client bean.
     * 
     * In production with AWS OpenSearch Service, you'd add SigV4 signing:
     * - Uses AWS credentials to sign every request
     * - No username/password needed
     * - IAM policies control access
     * 
     * For this learning project, we use a simple HTTP connection.
     * In production, add the aws-opensearch-signing dependency.
     */
    @Bean
    public OpenSearchClient openSearchClient() throws URISyntaxException {
        log.info("Configuring OpenSearch client for endpoint: {}", endpoint);

        HttpHost host = HttpHost.create(endpoint);

        var transport = ApacheHttpClient5TransportBuilder
                .builder(host)
                .setHttpClientConfigCallback(httpClientBuilder -> {
                    var connectionManager = PoolingAsyncClientConnectionManagerBuilder.create()
                            .setMaxConnTotal(100)
                            .setMaxConnPerRoute(50)
                            .build();
                    return httpClientBuilder.setConnectionManager(connectionManager);
                })
                .build();

        return new OpenSearchClient(transport);
    }
}
