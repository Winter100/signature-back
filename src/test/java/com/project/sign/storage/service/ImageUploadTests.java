package com.project.sign.storage.service;

import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.storage.config.StorageConfiguration;
import com.project.sign.storage.controller.StorageController;
import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import com.project.sign.storage.repository.ImageUploadRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ImageUploadTests {
    private static final String PNG = "image/png";
    private static final long OWNER = 1L;
    private final MemberRepository members = mock(MemberRepository.class);
    private final ImageUploadRepository uploads = mock(ImageUploadRepository.class);
    private final R2Storage storage = mock(R2Storage.class);
    private final ImageUploadService service = new ImageUploadService(members, uploads, storage,
            new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(R2Storage.class));

    @Test
    void signatureUploadNeverFallsBackToTheProfileBucket() {
        activeUser();
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> service.issue(OWNER, ImagePurpose.SIGNATURE, PNG, 123));
        verifyNoInteractions(storage, uploads);
        assertThatThrownBy(() -> new StorageConfiguration().signatureR2Storage("", "a".repeat(32),
                "profile", "profile", "test", "test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("separate private");
    }

    @Test
    void doesNotRegisterStorageComponentsWithoutABucket() {
        new ApplicationContextRunner()
                .withInitializer(context -> {
                    var sources = context.getEnvironment().getPropertySources();
                    sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                })
                .withUserConfiguration(StorageConfiguration.class, ImageUploadService.class, StorageController.class)
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(R2Storage.class)
                        .doesNotHaveBean(ImageUploadService.class)
                        .doesNotHaveBean(StorageController.class));
    }

    @Test
    void signsExactLengthTypeAndCreateOnlyHeader() {
        String accountId = "a".repeat(32);
        try (var r2 = new StorageConfiguration().r2Storage("", accountId, "test", "test", "test")) {
            var upload = pending(Instant.now().plusSeconds(60), 123);
            var signed = r2.presign(upload);
            assertThat(signed.signedHeaders())
                    .containsEntry("content-length", List.of("123"))
                    .containsEntry("content-type", List.of(PNG))
                    .containsEntry("if-none-match", List.of("*"));
            assertThat(signed.url().getQuery()).contains("X-Amz-Expires=300");
            assertThat(signed.url().getHost()).isEqualTo(accountId + ".r2.cloudflarestorage.com");
            assertThat(signed.url().getPath()).endsWith("/test/" + upload.getObjectKey());
        }
    }

    @Test
    void usesExplicitEndpointWithoutAnAccountId() {
        String host = "test-account.r2.cloudflarestorage.com";
        try (var r2 = new StorageConfiguration().r2Storage("https://" + host, "", "test", "test", "test")) {
            var signed = r2.presign(pending(Instant.now().plusSeconds(60), 123));
            assertThat(signed.url().getHost()).isEqualTo(host);
        }
    }

    @Test
    void rejectsInvalidEndpointInsteadOfFallingBackToAccountId() {
        var configuration = new StorageConfiguration();
        String host = "test-account.r2.cloudflarestorage.com";
        for (String endpoint : List.of("http://" + host, "https://" + host + "/bucket",
                "https://" + host + "?query=1", "https://user@" + host, "https://" + host + "#fragment")) {
            assertThatThrownBy(() -> configuration.r2Storage(endpoint, "a".repeat(32), "test", "test", "test"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("storage.r2.endpoint");
        }
    }

    @Test
    void rejectsInvalidDeclarations() {
        activeUser();
        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service.issue(OWNER, ImagePurpose.SIGNATURE, "image/jpeg", 123));
        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service.issue(OWNER, ImagePurpose.PROFILE, PNG, ImageUploadService.MAX_BYTES + 1));
        verifyNoInteractions(storage, uploads);
    }

    @Test
    void rejectsAnotherUsersUploadAndExpiredUploadBeforeReadingR2() {
        var expired = pending(Instant.now().minusSeconds(1), 123);
        assertStatus(HttpStatus.NOT_FOUND, () -> service.complete(OWNER + 1, expired.getId()));
        when(uploads.findByIdAndOwnerId(expired.getId(), OWNER)).thenReturn(Optional.of(expired));
        assertStatus(HttpStatus.GONE, () -> service.complete(OWNER, expired.getId()));
        verifyNoInteractions(storage);
    }

    @Test
    void verifiesMetadataAndTreatsConcurrentCompletionAsSuccess() {
        var upload = pending(Instant.now().plusSeconds(60), 123);
        var verified = mock(ImageUpload.class);
        when(verified.getExpiresAt()).thenReturn(upload.getExpiresAt());
        when(verified.getStatus()).thenReturn(ImageUpload.Status.VERIFIED);
        when(verified.getPurpose()).thenReturn(upload.getPurpose());
        activeUser();
        when(uploads.findByIdAndOwnerId(upload.getId(), OWNER))
                .thenReturn(Optional.of(upload)).thenReturn(Optional.of(verified));

        service.complete(OWNER, upload.getId());
        service.complete(OWNER, upload.getId());

        verify(uploads).markVerified(eq(upload.getId()), eq(OWNER), any());
        verify(storage).verifyMetadata(upload);
    }

    @Test
    void keepsUploadPendingOnStorageFailureOrMetadataMismatch() {
        var upload = pending(Instant.now().plusSeconds(60), 123);
        activeUser();
        when(uploads.findByIdAndOwnerId(upload.getId(), OWNER)).thenReturn(Optional.of(upload));
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .doThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT))
                .doNothing().when(storage).verifyMetadata(upload);
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> service.complete(OWNER, upload.getId()));
        assertStatus(HttpStatus.UNPROCESSABLE_CONTENT, () -> service.complete(OWNER, upload.getId()));
        verify(uploads, never()).markVerified(any(), any(), any());
        when(uploads.markVerified(eq(upload.getId()), eq(OWNER), any())).thenReturn(1);
        service.complete(OWNER, upload.getId());
    }

    @Test
    void checksR2MetadataWithoutDownloadingObject() {
        var upload = pending(Instant.now().plusSeconds(60), 3);
        var client = mock(S3Client.class);
        try (var r2 = new R2Storage("test", client, mock(S3Presigner.class))) {
            when(client.headObject(org.mockito.ArgumentMatchers.<Consumer<HeadObjectRequest.Builder>>any()))
                    .thenThrow(S3Exception.builder().statusCode(404).build())
                    .thenReturn(metadata("image/jpeg", 3))
                    .thenReturn(metadata(PNG, 2))
                    .thenReturn(metadata(PNG, 3));
            assertStatus(HttpStatus.CONFLICT, () -> r2.verifyMetadata(upload));
            assertStatus(HttpStatus.UNPROCESSABLE_CONTENT, () -> r2.verifyMetadata(upload));
            assertStatus(HttpStatus.UNPROCESSABLE_CONTENT, () -> r2.verifyMetadata(upload));
            r2.verifyMetadata(upload);
            verify(client, times(4)).headObject(
                    org.mockito.ArgumentMatchers.<Consumer<HeadObjectRequest.Builder>>any());
            verifyNoMoreInteractions(client);
        }
    }

    private void activeUser() {
        var user = mock(Member.class);
        when(members.findByIdAndDeletedAtIsNull(OWNER)).thenReturn(Optional.of(user));
    }

    private static ImageUpload pending(Instant expiresAt, int length) {
        return new ImageUpload(UUID.randomUUID(), OWNER, ImagePurpose.PROFILE, PNG, length,
                expiresAt.minusSeconds(1800), expiresAt);
    }

    private static HeadObjectResponse metadata(String type, long length) {
        return HeadObjectResponse.builder().contentType(type).contentLength(length).build();
    }

    private static void assertStatus(HttpStatus status, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                exception -> assertThat(exception.getStatusCode()).isEqualTo(status));
    }
}
