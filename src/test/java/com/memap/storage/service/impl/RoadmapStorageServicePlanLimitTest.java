package com.memap.storage.service.impl;

import com.memap.storage.client.PaymentServiceClient;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.exception.AppException;
import com.memap.storage.repository.RoadmapStorageRepository;
import com.memap.storage.repository.StoragePeriodUsageRepository;
import com.memap.storage.client.PaymentServiceClient.UploadEntitlement;
import com.memap.storage.entity.StoragePeriodUsage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadmapStorageServicePlanLimitTest {
    private final RoadmapStorageRepository repository = mock(RoadmapStorageRepository.class);
    private final PaymentServiceClient payment = mock(PaymentServiceClient.class);
    private final StoragePeriodUsageRepository periodUsage = mock(StoragePeriodUsageRepository.class);
    private final RoadmapStorageServiceImpl service = new RoadmapStorageServiceImpl(repository, payment, periodUsage);

    @Test
    void paymentTimeoutFailsClosedBeforeStorageUsageOrUploadCanChange() {
        when(payment.getUploadEntitlement("owner-1")).thenThrow(new IllegalStateException("payment unavailable"));

        assertThatThrownBy(() -> service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1}), "roadmap-1", "owner-1", "op-1"))
                .isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(repository);
    }

    @Test
    void periodUploadLimitBlocksAdditionalBytesAndKeepsStoredUsage() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(1_073_741_824L).fileCount(1).maxStorage(20_073_741_824L).build();
        when(payment.getUploadEntitlement("owner-1")).thenReturn(new UploadEntitlement("period-1", 1_073_741_824L));
        when(repository.findAllByOwnerId("owner-1")).thenReturn(java.util.List.of(existing));
        when(periodUsage.findByOwnerIdAndPeriodId("owner-1", "period-1")).thenReturn(Optional.of(
                StoragePeriodUsage.builder().ownerId("owner-1").periodId("period-1")
                        .periodUploadedBytes(1_073_741_824L).build()));
        when(repository.findByRoadmapId("roadmap-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1}), "roadmap-1", "owner-1", "op-2"))
                .isInstanceOf(AppException.class);

        verify(repository, never()).save(any());
        verify(repository, never()).delete(any());
        org.assertj.core.api.Assertions.assertThat(existing.getUsedStorage()).isEqualTo(1_073_741_824L);
    }

    @Test
    void optionalTotalStorageCapBlocksNewBytesWithoutChangingStoredUsage() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(10L).totalStoredBytes(10L).fileCount(1).build();
        ReflectionTestUtils.setField(service, "maxTotalStorageBytes", 10L);
        when(payment.getUploadEntitlement("owner-1")).thenReturn(new UploadEntitlement("period-1", 100L));
        when(periodUsage.findByOwnerIdAndPeriodId("owner-1", "period-1")).thenReturn(Optional.empty());
        when(repository.findAllByOwnerId("owner-1")).thenReturn(java.util.List.of(existing));

        assertThatThrownBy(() -> service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1}), "roadmap-1", "owner-1", "op-cap"))
                .isInstanceOf(AppException.class);

        verify(repository, never()).save(any());
        verify(payment, never()).mutateUploadReservation(any(), any(), any(), any(), anyLong());
        org.assertj.core.api.Assertions.assertThat(existing.getTotalStoredBytes()).isEqualTo(10L);
    }

    @Test
    void deletingStoredFileReducesRetainedBytesButDoesNotRefundPeriodUploadBytes() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(10L).totalStoredBytes(10L).periodUploadedBytes(10L).fileCount(2).build();
        when(repository.findByRoadmapId("roadmap-1")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));

        service.deleteRoadmapFile(4L, "roadmap-1");

        org.assertj.core.api.Assertions.assertThat(existing.getUsedStorage()).isEqualTo(6L);
        org.assertj.core.api.Assertions.assertThat(existing.getTotalStoredBytes()).isEqualTo(6L);
        org.assertj.core.api.Assertions.assertThat(existing.getPeriodUploadedBytes()).isEqualTo(10L);
        org.assertj.core.api.Assertions.assertThat(existing.getFileCount()).isEqualTo(1);
        verifyNoInteractions(periodUsage);
    }

    @Test
    void uploadIntoRoadmapCreatedInOlderPeriodUsesCurrentPeriodQuota() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(40L).totalStoredBytes(40L).periodId("old-period")
                .periodUploadedBytes(30L).fileCount(2).build();
        when(payment.getUploadEntitlement("owner-1")).thenReturn(new UploadEntitlement("current-period", 100L));
        when(repository.findAllByOwnerId("owner-1")).thenReturn(java.util.List.of(existing));
        when(repository.findByRoadmapId("roadmap-1")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(periodUsage.findByOwnerIdAndPeriodId("owner-1", "current-period")).thenReturn(Optional.empty());
        when(periodUsage.save(any())).thenAnswer(call -> call.getArgument(0));

        org.assertj.core.api.Assertions.assertThat(service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1, 2, 3, 4, 5}),
                "roadmap-1", "owner-1", "op-new-period")).isEqualTo("current-period");

        org.assertj.core.api.Assertions.assertThat(existing.getUsedStorage()).isEqualTo(45L);
        org.assertj.core.api.Assertions.assertThat(existing.getTotalStoredBytes()).isEqualTo(45L);
        org.assertj.core.api.Assertions.assertThat(existing.getPeriodId()).isEqualTo("current-period");
        org.assertj.core.api.Assertions.assertThat(existing.getPeriodUploadedBytes()).isEqualTo(5L);
        verify(payment).mutateUploadReservation("owner-1", "current-period", "op-new-period", "reserve", 5L);
    }

    @Test
    void transientReservationFailureRetriesWithSameIdempotencyKey() {
        RoadmapStorage existing = RoadmapStorage.builder().roadmapId("roadmap-1").ownerId("owner-1")
                .usedStorage(0L).totalStoredBytes(0L).periodUploadedBytes(0L).fileCount(0).build();
        when(payment.getUploadEntitlement("owner-1")).thenReturn(new UploadEntitlement("period-1", 100L));
        when(repository.findAllByOwnerId("owner-1")).thenReturn(java.util.List.of(existing));
        when(repository.findByRoadmapId("roadmap-1")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(periodUsage.findByOwnerIdAndPeriodId("owner-1", "period-1")).thenReturn(Optional.empty());
        when(periodUsage.save(any())).thenAnswer(call -> call.getArgument(0));
        doThrow(new IllegalStateException("request timeout")).doNothing()
                .when(payment).mutateUploadReservation("owner-1", "period-1", "op-retry", "reserve", 5L);

        org.assertj.core.api.Assertions.assertThat(service.uploadRoadmapFile(
                new MockMultipartFile("file", "new.txt", "text/plain", new byte[]{1, 2, 3, 4, 5}),
                "roadmap-1", "owner-1", "op-retry")).isEqualTo("period-1");

        verify(payment, times(2)).mutateUploadReservation("owner-1", "period-1", "op-retry", "reserve", 5L);
        org.assertj.core.api.Assertions.assertThat(existing.getUsedStorage()).isEqualTo(5L);
    }
}
