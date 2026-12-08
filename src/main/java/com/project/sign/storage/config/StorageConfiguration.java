package com.project.sign.storage.config;

import com.project.sign.storage.service.R2Storage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty("storage.r2.bucket")
@EnableScheduling
public class StorageConfiguration {
    @Bean
    @Primary
    public R2Storage r2Storage(@Value("${storage.r2.endpoint:}") String configuredEndpoint,
                               @Value("${storage.r2.account-id:${STORAGE_R2_ACCOUNT_ID:}}") String accountId,
                               @Value("${storage.r2.bucket}") String bucket,
                               @Value("${storage.r2.access-key-id:${STORAGE_R2_ACCESS_KEY_ID:}}") String accessKey,
                               @Value("${storage.r2.secret-access-key:${STORAGE_R2_SECRET_ACCESS_KEY:}}") String secretKey) {
        if (bucket.isBlank() || accessKey.isBlank() || secretKey.isBlank()) {
            throw new IllegalArgumentException("R2 bucket and credentials are required");
        }
        URI endpoint = resolveEndpoint(configuredEndpoint, accountId);
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        var settings = S3Configuration.builder().pathStyleAccessEnabled(true).build();
        var client = S3Client.builder()
                .endpointOverride(endpoint).region(Region.of("auto")).credentialsProvider(credentials)
                .serviceConfiguration(settings)
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(Duration.ofSeconds(20)).apiCallAttemptTimeout(Duration.ofSeconds(8)).build())
                .build();
        var presigner = S3Presigner.builder()
                .endpointOverride(endpoint).region(Region.of("auto")).credentialsProvider(credentials)
                .serviceConfiguration(settings).build();
        return new R2Storage(bucket, client, presigner);
    }

    @Bean
    @ConditionalOnProperty("storage.r2.signature-bucket")
    public R2Storage signatureR2Storage(
            @Value("${storage.r2.endpoint:}") String endpoint,
            @Value("${storage.r2.account-id:${STORAGE_R2_ACCOUNT_ID:}}") String accountId,
            @Value("${storage.r2.bucket}") String profileBucket,
            @Value("${storage.r2.signature-bucket}") String signatureBucket,
            @Value("${storage.r2.signature-access-key-id:}") String accessKey,
            @Value("${storage.r2.signature-secret-access-key:}") String secretKey) {
        if (profileBucket.strip().equalsIgnoreCase(signatureBucket.strip())) {
            throw new IllegalArgumentException("Signature storage requires a separate private R2 bucket");
        }
        return r2Storage(endpoint, accountId, signatureBucket, accessKey, secretKey);
    }

    private static URI resolveEndpoint(String configuredEndpoint, String accountId) {
        if (configuredEndpoint.isBlank()) {
            if (!accountId.matches("[0-9a-fA-F]{32}")) {
                throw new IllegalArgumentException("R2 account ID is required when storage.r2.endpoint is blank");
            }
            return URI.create("https://" + accountId + ".r2.cloudflarestorage.com");
        }

        URI endpoint = URI.create(configuredEndpoint.strip());
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
                || endpoint.getRawFragment() != null
                || (!endpoint.getRawPath().isEmpty() && !"/".equals(endpoint.getRawPath()))) {
            throw new IllegalArgumentException("storage.r2.endpoint must be an HTTPS URL without a bucket path, query, fragment or user info");
        }
        return endpoint;
    }
}
