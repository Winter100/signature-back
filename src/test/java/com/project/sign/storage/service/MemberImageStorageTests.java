package com.project.sign.storage.service;

import com.project.sign.member.repository.MemberRepository;
import com.project.sign.storage.repository.ImageDeletionRepository;
import com.project.sign.storage.repository.ImageUploadRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MemberImageStorageTests {
    @Test
    void treatsMissingObjectAsDeleted() {
        S3Client client = mock(S3Client.class);
        when(client.deleteObject(org.mockito.ArgumentMatchers.<Consumer<DeleteObjectRequest.Builder>>any()))
                .thenThrow(NoSuchKeyException.builder().statusCode(404).build());
        try (var r2 = new R2Storage("test", client, mock(S3Presigner.class))) {
            r2.delete("members/profile/missing");
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logsStorageOutageOnceWithoutRawSdkDetails(CapturedOutput output) {
        S3Client client = mock(S3Client.class);
        String privateUrl = "https://storage.example/private?X-Amz-Signature=secret";
        when(client.copyObject(org.mockito.ArgumentMatchers.<Consumer<CopyObjectRequest.Builder>>any()))
                .thenThrow(S3Exception.builder().statusCode(503).requestId("r2-test-id").message(privateUrl).build());
        try (var r2 = new R2Storage("test", client, mock(S3Presigner.class))) {
            assertThatThrownBy(() -> r2.promote("staging/private-source", "members/profile/private-target"))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            error -> assertThat(error.getStatusCode().value()).isEqualTo(503));
        }

        assertThat(output.getOut().lines().filter(line -> line.contains("event=storage.r2.unavailable")))
                .singleElement().asString()
                .contains("operation=copy", "exceptionType=S3Exception", "storageStatus=503", "storageRequestId=r2-test-id")
                .doesNotContain(privateUrl, "private-source", "private-target");
    }

    @Test
    void promotesWithR2CreateOnlyHeaderAndAcceptsAnExistingDestination() {
        S3Client client = mock(S3Client.class);
        when(client.copyObject(org.mockito.ArgumentMatchers.<Consumer<CopyObjectRequest.Builder>>any()))
                .thenAnswer(invocation -> {
                    Consumer<CopyObjectRequest.Builder> configure = invocation.getArgument(0);
                    var builder = CopyObjectRequest.builder();
                    configure.accept(builder);
                    CopyObjectRequest request = builder.build();
                    assertThat(request.sourceBucket()).isEqualTo("test");
                    assertThat(request.sourceKey()).isEqualTo("staging/test");
                    assertThat(request.destinationKey()).isEqualTo("members/profile/test");
                    assertThat(request.overrideConfiguration().orElseThrow().headers()
                            .get("cf-copy-destination-if-none-match")).containsExactly("*");
                    return CopyObjectResponse.builder().build();
                })
                .thenThrow(S3Exception.builder().statusCode(412).build());
        try (var r2 = new R2Storage("test", client, mock(S3Presigner.class))) {
            r2.promote("staging/test", "members/profile/test");
            r2.promote("staging/test", "members/profile/test");
        }
    }

    @Test
    void cleansOnlyOldUnreferencedObjectsAndRetriesFailedDeletion() {
        var members = mock(MemberRepository.class);
        var r2 = mock(R2Storage.class);
        ObjectProvider<R2Storage> provider = new ObjectProvider<>() {
            @Override
            public R2Storage getIfAvailable() {
                return r2;
            }
        };
        var deletions = mock(ImageDeletionRepository.class);
        var storage = new MemberImageStorage(provider, mock(ImageUploadRepository.class), members,
                mock(com.project.sign.member.repository.PlatformRepository.class), deletions,
                mock(TransactionTemplate.class));
        String prefix = "members/profile/";
        UUID current = UUID.randomUUID();
        UUID orphan = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        UUID reserved = UUID.randomUUID();
        Instant old = Instant.now().minus(3, ChronoUnit.DAYS);
        when(members.existsByProfileImageKey(current)).thenReturn(true);
        when(deletions.existsById(prefix + reserved)).thenReturn(true);
        doAnswer(invocation -> {
            Consumer<S3Object> action = invocation.getArgument(1);
            action.accept(S3Object.builder().key(prefix + current).lastModified(old).build());
            action.accept(S3Object.builder().key(prefix + orphan).lastModified(old).build());
            action.accept(S3Object.builder().key(prefix + reserved).lastModified(old).build());
            action.accept(S3Object.builder().key(prefix + recent).lastModified(Instant.now()).build());
            return null;
        }).when(r2).forEachObject(eq(prefix), any());
        doThrow(S3Exception.builder().statusCode(503).build()).doNothing().when(r2).delete(prefix + orphan);

        storage.deleteUnreferencedImages();
        storage.deleteUnreferencedImages();

        verify(r2, times(2)).delete(prefix + orphan);
        verify(r2, never()).delete(prefix + current);
        verify(r2, never()).delete(prefix + recent);
        verify(r2, never()).delete(prefix + reserved);
    }
}
