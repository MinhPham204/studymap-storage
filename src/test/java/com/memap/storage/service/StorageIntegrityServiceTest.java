package com.memap.storage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.memap.storage.entity.FileMetadata;
import com.memap.storage.repository.FileMetadataRepository;
import com.memap.storage.storage.IStorageBackend;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class StorageIntegrityServiceTest {
  private final FileMetadataRepository repository = mock(FileMetadataRepository.class);
  private final IStorageBackend backend = mock(IStorageBackend.class);

  @Test void inventoryClassifiesValidMissingMismatchAndOrphanWithoutMutation() {
    when(repository.findAll()).thenReturn(List.of(
        metadata("f-valid", "2026/12/a.pdf", "hello".getBytes(), "5d41402abc4b2a76b9719d911017c592"),
        metadata("f-missing", "2026/12/missing.pdf", new byte[0], null),
        metadata("f-bad", "2026/12/bad.pdf", "hello".getBytes(), "00000000000000000000000000000000"),
        metadata("f-size", "2026/12/size.pdf", "hell".getBytes(), null)));
    when(backend.listKeys()).thenReturn(Set.of("2026/12/a.pdf", "2026/12/bad.pdf", "2026/12/size.pdf", "orphan.bin"));
    when(backend.load("2026/12/a.pdf")).thenReturn(new ByteArrayResource("hello".getBytes()));
    when(backend.load("2026/12/bad.pdf")).thenReturn(new ByteArrayResource("hello".getBytes()));
    when(backend.load("2026/12/size.pdf")).thenReturn(new ByteArrayResource("hello".getBytes()));

    var report = new StorageIntegrityService(repository, backend).inspect(20);

    assertThat(report.files()).extracting(StorageIntegrityService.Row::status).containsExactly(
        StorageIntegrityService.Status.VALID, StorageIntegrityService.Status.MISSING_OBJECT,
        StorageIntegrityService.Status.CHECKSUM_MISMATCH, StorageIntegrityService.Status.SIZE_MISMATCH);
    assertThat(report.orphanObjectKeys()).containsExactly("orphan.bin");
    org.mockito.Mockito.verify(backend, org.mockito.Mockito.never()).delete(org.mockito.ArgumentMatchers.anyString());
  }

  @Test void backendFailureMarksRowsUnverifiableAndDoesNotReportMissingOrphans() {
    when(repository.findAll()).thenReturn(List.of(metadata("f1", "2026/12/a.pdf", new byte[0], null)));
    when(backend.listKeys()).thenThrow(new IllegalStateException("offline"));

    var report = new StorageIntegrityService(repository, backend).inspect(20);

    assertThat(report.backendStatus()).isEqualTo("UNAVAILABLE");
    assertThat(report.files()).extracting(StorageIntegrityService.Row::status)
        .containsExactly(StorageIntegrityService.Status.UNVERIFIABLE);
    assertThat(report.orphanObjectKeys()).isEmpty();
  }

  private static FileMetadata metadata(String id, String key, byte[] bytes, String checksum) {
    return FileMetadata.builder().id(id).storagePath(key).size((long) bytes.length).md5Checksum(checksum).build();
  }
}
