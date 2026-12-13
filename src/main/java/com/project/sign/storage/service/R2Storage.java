package com.project.sign.storage.service;

import com.project.sign.storage.entities.ImageUpload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public final class R2Storage implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(R2Storage.class);
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_+/=-]{1,128}");

    private final String bucket;
    private final S3Client client;
    private final S3Presigner presigner;

    public R2Storage(String bucket, S3Client client, S3Presigner presigner) {
        this.bucket = bucket;
        this.client = client;
        this.presigner = presigner;
    }

    PresignedPutObjectRequest presign(ImageUpload upload) {
        return presigner.presignPutObject(request -> request.signatureDuration(Duration.ofMinutes(5))
                .putObjectRequest(put -> put.bucket(bucket).key(upload.getObjectKey())
                        .contentType(upload.getContentType()).contentLength(upload.getContentLength())
                        .ifNoneMatch("*")));
    }

    void verifyMetadata(ImageUpload upload) {
        try {
            var metadata = client.headObject(request -> request.bucket(bucket).key(upload.getObjectKey()));
            if (!Long.valueOf(upload.getContentLength()).equals(metadata.contentLength())
                    || !upload.getContentType().equals(metadata.contentType())) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                        "업로드한 이미지의 Content-Type 또는 크기가 일치하지 않습니다.");
            }
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "업로드한 파일을 찾을 수 없습니다.", e);
            }
            throw unavailable("head", e);
        } catch (SdkException e) {
            throw unavailable("head", e);
        }
    }

    void promote(String source, String target) {
        try {
            client.copyObject(request -> request.sourceBucket(bucket).sourceKey(source)
                    .destinationBucket(bucket).destinationKey(target)
                    .overrideConfiguration(config -> config.putHeader("cf-copy-destination-if-none-match", "*")));
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "검증된 임시 이미지가 없습니다.", e);
            }
            if (e.statusCode() != 412) {
                throw unavailable("copy", e);
            }
        } catch (SdkException e) {
            throw unavailable("copy", e);
        }
    }

    MemberImageStorage.Image readPermanent(String key) {
        try (var object = client.getObject(request -> request.bucket(bucket).key(key))) {
            Long length = object.response().contentLength();
            String type = object.response().contentType();
            if (length == null || length < 1 || length > ImageUploadService.MAX_BYTES
                    || !("image/png".equals(type) || "image/jpeg".equals(type))) {
                object.abort();
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            try {
                byte[] bytes = object.readNBytes(Math.toIntExact(length + 1));
                if (bytes.length != length) {
                    object.abort();
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                return new MemberImageStorage.Image(type, bytes);
            } catch (IOException e) {
                object.abort();
                throw e;
            }
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "이미지를 찾을 수 없습니다.", e);
            }
            throw unavailable("read", e);
        } catch (IOException | SdkException e) {
            throw unavailable("read", e);
        }
    }

    void forEachObject(String prefix, Consumer<S3Object> action) {
        client.listObjectsV2Paginator(request -> request.bucket(bucket).prefix(prefix))
                .contents().forEach(action);
    }

    void delete(String key) {
        try {
            client.deleteObject(request -> request.bucket(bucket).key(key));
        } catch (NoSuchKeyException ignored) {
            // The requested object is already absent.
        }
    }

    private static ResponseStatusException unavailable(String operation, Exception e) {
        S3Exception response = e instanceof S3Exception failure ? failure : null;
        String requestId = response == null ? null : response.requestId();
        log.warn("event=storage.r2.unavailable operation={} exceptionType={} storageStatus={} storageRequestId={}",
                operation, e.getClass().getSimpleName(), response == null ? null : response.statusCode(),
                requestId != null && REQUEST_ID.matcher(requestId).matches() ? requestId : null);
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "이미지 저장소에 연결할 수 없습니다.", e);
    }

    @Override
    public void close() {
        try {
            presigner.close();
        } finally {
            client.close();
        }
    }
}
