package com.memap.storage.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.storage.config.StorageConfig;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MinioClient;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/** Range reads below the controller (task 1.6): the default skip/limit path and MinIO's native offset/length. */
class StorageRangeTest {
    private static String read(Resource resource) throws Exception {
        try (var in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    private static final IStorageBackend LOCAL_LIKE = new IStorageBackend() {
        public String store(MultipartFile file) { return "p"; }
        public Resource load(String path) { return new ByteArrayResource("0123456789".getBytes(StandardCharsets.UTF_8)); }
        public boolean delete(String path) { return true; }
        public boolean exists(String path) { return true; }
        public void init() { }
    };

    @Test void defaultRangeSkipsToTheOffsetAndStopsAfterTheLength() throws Exception {
        assertThat(read(LOCAL_LIKE.loadRange("p", 2, 3))).isEqualTo("234");
        assertThat(read(LOCAL_LIKE.loadRange("p", 0, 10))).isEqualTo("0123456789");
        assertThat(read(LOCAL_LIKE.loadRange("p", 9, 1))).isEqualTo("9");
    }

    @Test void minioRangeAsksTheServerForOnlyThatSlice() throws Exception {
        var client = mock(MinioClient.class);
        var config = mock(StorageConfig.class);
        var props = new StorageConfig.Minio();
        props.setBucketName("bucket");
        when(config.getMinio()).thenReturn(props);
        when(client.getObject(any(GetObjectArgs.class))).thenReturn(mock(GetObjectResponse.class));
        var backend = new MinioStorageBackend(client, config);

        assertThat(backend.loadRange("2024/01/clip.mp4", 100, 50)).isNotNull();

        var args = ArgumentCaptor.forClass(GetObjectArgs.class);
        verify(client).getObject(args.capture());
        assertThat(args.getValue().offset()).isEqualTo(100L);
        assertThat(args.getValue().length()).isEqualTo(50L);
        assertThat(args.getValue().object()).isEqualTo("2024/01/clip.mp4");
        assertThat(ReflectionTestUtils.getField(backend, "minioClient")).isSameAs(client);
    }
}
