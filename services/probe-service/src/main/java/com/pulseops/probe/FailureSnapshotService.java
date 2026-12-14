package com.pulseops.probe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class FailureSnapshotService {

    private static final Logger log = LoggerFactory.getLogger(FailureSnapshotService.class);

    private final S3Client s3;
    private final String bucket;
    private final StringRedisTemplate redis;
    private volatile boolean bucketReady = false;

    public FailureSnapshotService(
            @Value("${pulseops.s3.endpoint}") String endpoint,
            @Value("${pulseops.s3.access-key}") String accessKey,
            @Value("${pulseops.s3.secret-key}") String secretKey,
            @Value("${pulseops.s3.bucket:pulseops-snapshots}") String bucket,
            StringRedisTemplate redis) {
        this.bucket = bucket;
        this.redis = redis;
        this.s3 = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKey, secretKey)))
                .build();
    }

    public String recordFailure(String url, int statusCode, String error) {
        String key = "failures/" + Instant.now().toEpochMilli() + "-" + UUID.randomUUID() + ".json";
        try {
            ensureBucket();
            String payload = String.format(
                    "{\"url\":\"%s\",\"statusCode\":%d,\"error\":\"%s\",\"capturedAt\":\"%s\"}",
                    url, statusCode, error != null ? error.replace("\"", "'") : "", Instant.now());
            s3.putObject(
                    PutObjectRequest.builder().bucket(bucket).key(key).contentType("application/json").build(),
                    RequestBody.fromString(payload, StandardCharsets.UTF_8));
            log.info("Uploaded failure snapshot to S3 key={}", key);
        } catch (Exception ex) {
            log.warn("S3 snapshot upload failed: {}", ex.getMessage());
            key = null;
        }

        // Redis 60-second cooldown: prevents spamming alerts if a target fails
        // repeatedly
        try {
            Boolean firstFailure = redis.opsForValue()
                    .setIfAbsent("cooldown:" + url, "1", Duration.ofSeconds(60));
            if (Boolean.TRUE.equals(firstFailure)) {
                String alert = url + " FAILED (" + (error != null ? error : "HTTP " + statusCode) + ") snapshot=" + key;
                redis.opsForList().rightPush("pulseops:alerts", alert);
                log.warn("Queued new alert event in Redis: {}", alert);
            } else {
                log.info("Suppressed duplicate alert (60s Redis cooldown active) for url={}", url);
            }
        } catch (Exception ex) {
            log.warn("Redis alert queueing failed: {}", ex.getMessage());
        }

        return key;
    }

    private void ensureBucket() {
        if (bucketReady)
            return;
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (NoSuchBucketException e) {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
        }
        bucketReady = true;
    }
}