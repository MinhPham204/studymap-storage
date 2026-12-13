package com.memap.storage.service;

import com.memap.storage.entity.UploadOperation;
import com.memap.storage.repository.UploadOperationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class UploadOperationRecoveryRunner implements ApplicationRunner {
  private final UploadOperationRepository operations;
  private final RoadmapStorageService roadmapStorageService;

  @Override
  public void run(ApplicationArguments args) {
    for (UploadOperation operation : operations.findByStateIn(java.util.List.of(
        UploadOperation.State.COMMIT_PENDING, UploadOperation.State.RESERVATION_PENDING))) {
      try {
        if (!org.springframework.util.StringUtils.hasText(operation.getPeriodId())
            || "legacy".equals(operation.getPeriodId())
            || !org.springframework.util.StringUtils.hasText(operation.getOwnerId()) || operation.getSize() == null) {
          log.warn("Upload operation remains pending due to incomplete recovery context: {}", operation.getId());
          continue;
        }
        if (operation.getState() == UploadOperation.State.COMMIT_PENDING) {
          roadmapStorageService.commitRoadmapUpload(operation.getRoadmapOwnerId(), operation.getPeriodId(),
              operation.getId(), operation.getSize());
          operation.setState(UploadOperation.State.COMPLETED);
        } else {
          roadmapStorageService.releaseRoadmapUpload(operation.getRoadmapOwnerId(), operation.getPeriodId(),
              operation.getId(), operation.getSize());
          operation.setState(UploadOperation.State.COMPENSATED);
        }
        operation.setLastFailure(null);
        operation.setUpdatedAt(new java.util.Date());
        operations.save(operation);
      } catch (RuntimeException unresolved) {
        log.warn("Upload operation recovery remains pending: id={}, state={}, cause={}", operation.getId(),
            operation.getState(), unresolved.getClass().getSimpleName());
      }
    }
  }
}
