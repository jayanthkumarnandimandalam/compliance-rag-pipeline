package com.compliance.rag.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

@Configuration
public class BedrockConfig {

    @Value("${aws.region}")
    private String awsRegion;

    /**
     * Creates the AWS Bedrock Runtime client.
     * 
     * WHY DefaultCredentialsProvider?
     * - It checks: env vars → system props → ~/.aws/credentials → IAM role
     * - This means the same code works locally (credentials file) and in production (IAM role)
     * - No hardcoded keys ever.
     */
    @Bean
    public BedrockRuntimeClient bedrockRuntimeClient() {
        return BedrockRuntimeClient.builder()
                .region(Region.of(awsRegion))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }
}
