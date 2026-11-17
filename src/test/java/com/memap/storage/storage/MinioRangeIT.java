package com.memap.storage.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.memap.storage.config.StorageConfig;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.RemoveBucketArgs;
import io.minio.RemoveObjectArgs;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/**
 * Range read against a real MinIO (add-community-reply-images-and-post-clips task 1.6). Skipped unless
 * MINIO_IT_ENDPOINT, MINIO_IT_ACCESS_KEY and MINIO_IT_SECRET_KEY are set. It creates a throwaway bucket and removes it
 * afterwards; it never touches the application bucket.
 *
 * <pre>
 * MINIO_IT_ENDPOINT=http://localhost:9000 MINIO_IT_ACCESS_KEY=... MINIO_IT_SECRET_KEY=... ./mvnw.cmd -Dtest=MinioRangeIT test
 * </pre>
 */
class MinioRangeIT {
    private static String env(String name) { return System.getenv(name); }

    @Test void loadRangeReturnsOnlyTheRequestedBytes() throws Exception {
        assumeTrue(env("MINIO_IT_ENDPOINT") != null && env("MINIO_IT_ACCESS_KEY") != null && env("MINIO_IT_SECRET_KEY") != null,
                "MinIO environment variables are not set");
        var client = MinioClient.builder().endpoint(env("MINIO_IT_ENDPOINT"))
                .credentials(env("MINIO_IT_ACCESS_KEY"), env("MINIO_IT_SECRET_KEY")).build();
        String bucket = "range-it-" + UUID.randomUUID().toString().substring(0, 8);
        var config = new StorageConfig();
        var minio = new StorageConfig.Minio();
        minio.setBucketName(bucket);
        config.setMinio(minio);
        var backend = new MinioStorageBackend(client, config);
        String path = null;
        try {
            client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            path = backend.store(new MockMultipartFile("file", "a.bin", "application/octet-stream",
                    "0123456789".getBytes(StandardCharsets.UTF_8)));

            try (var in = backend.loadRange(path, 2, 3).getInputStream()) {
                assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("234");
            }
            try (var in = backend.loadRange(path, 7, 3).getInputStream()) {
                assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("789");
            }
            try (var in = backend.load(path).getInputStream()) {
                assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("0123456789");
            }
        } finally {
            if (path != null) client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(path).build());
            if (client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build()))
                client.removeBucket(RemoveBucketArgs.builder().bucket(bucket).build());
        }
    }
}
