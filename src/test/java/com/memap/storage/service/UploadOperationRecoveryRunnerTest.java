package com.memap.storage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.storage.entity.UploadOperation;
import com.memap.storage.repository.UploadOperationRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class UploadOperationRecoveryRunnerTest {
  private final UploadOperationRepository operations = mock(UploadOperationRepository.class);
  private final RoadmapStorageService roadmapStorageService = mock(RoadmapStorageService.class);

  @Test void restartsPendingQuotaCommitUsingSameIdempotencyKey() {
    UploadOperation op = operation(UploadOperation.State.COMMIT_PENDING);
    when(operations.findByStateIn(any())).thenReturn(List.of(op));
    when(operations.save(any())).thenAnswer(call -> call.getArgument(0));

    new UploadOperationRecoveryRunner(operations, roadmapStorageService).run(null);

    verify(roadmapStorageService).commitRoadmapUpload("owner-1", "period-1", "op-1", 10L);
    assertThat(op.getState()).isEqualTo(UploadOperation.State.COMPLETED);
  }

  @Test void releasesAmbiguousReservationAfterRestartAndMarksItCompensated() {
    UploadOperation op = operation(UploadOperation.State.RESERVATION_PENDING);
    when(operations.findByStateIn(any())).thenReturn(List.of(op));
    when(operations.save(any())).thenAnswer(call -> call.getArgument(0));

    new UploadOperationRecoveryRunner(operations, roadmapStorageService).run(null);

    verify(roadmapStorageService).releaseRoadmapUpload("owner-1", "period-1", "op-1", 10L);
    assertThat(op.getState()).isEqualTo(UploadOperation.State.COMPENSATED);
  }

  private static UploadOperation operation(UploadOperation.State state) {
    UploadOperation op = new UploadOperation();
    op.setId("op-1");
    op.setOwnerId("owner-1");
    op.setRoadmapOwnerId("owner-1");
    op.setPeriodId("period-1");
    op.setSize(10L);
    op.setState(state);
    return op;
  }
}
