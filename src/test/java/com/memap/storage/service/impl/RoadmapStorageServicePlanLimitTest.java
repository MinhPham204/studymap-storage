package com.memap.storage.service.impl;

import com.memap.storage.client.PaymentServiceClient;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.exception.AppException;
import com.memap.storage.repository.RoadmapStorageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadmapStorageServicePlanLimitTest {
    private final RoadmapStorageRepository repository = mock(RoadmapStorageRepository.class);
    private final PaymentServiceClient payment = mock(PaymentServiceClient.class);
    private final RoadmapStorageServiceImpl service = new RoadmapStorageServiceImpl(repository, payment);

    @Test
    void paymentTimeoutFailsClosedBeforeStorageUsageOrUploadCanChange() {
        when(payment.getMaxStoragePerRoadmap("owner-1")).thenThrow(new IllegalStateException("payment unavailable"));

        assertThatThrownBy(() -> service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1}), "roadmap-1", "owner-1"))
                .isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(repository);
    }

    @Test
    void downgradeBlocksAdditionalBytesButDoesNotDeleteExistingUsage() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(1_073_741_824L).fileCount(1).maxStorage(20_073_741_824L).build();
        when(payment.getMaxStoragePerRoadmap("owner-1")).thenReturn(1_073_741_824L);
        when(repository.findByRoadmapId("roadmap-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1}), "roadmap-1", "owner-1"))
                .isInstanceOf(AppException.class);

        verify(repository, never()).save(any());
        verify(repository, never()).delete(any());
        org.assertj.core.api.Assertions.assertThat(existing.getUsedStorage()).isEqualTo(1_073_741_824L);
    }
}
