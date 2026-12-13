package com.memap.storage.service.impl;

import com.memap.storage.client.PaymentServiceClient;
import com.memap.storage.dto.response.RoadmapStorageResponse;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.repository.RoadmapStorageRepository;
import com.memap.storage.repository.StoragePeriodUsageRepository;
import com.memap.storage.entity.StoragePeriodUsage;
import com.memap.storage.service.RoadmapStorageService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Slf4j
@Service
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
public class RoadmapStorageServiceImpl implements RoadmapStorageService {
    @Value("${app.storage.max-total-bytes:0}")
    @NonFinal
    long maxTotalStorageBytes;
    RoadmapStorageRepository roadmapStorageRepository;
    PaymentServiceClient paymentServiceClient;
    StoragePeriodUsageRepository periodUsageRepository;

    @Override
    public RoadmapStorage findByRoadmapId(String roadmapId) {
        return roadmapStorageRepository.findByRoadmapId(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_STORAGE_NOT_FOUND));
    }

    @Override
    public List<RoadmapStorage> findAllByOwnerId(String ownerId) {
        return roadmapStorageRepository.findAllByOwnerId(ownerId);
    }

    @Override
    public void updateStorageQuota(Long maxStorageCapacity, String ownerId) {
        List<RoadmapStorage> storages = roadmapStorageRepository.findAllByOwnerId(ownerId);
        storages.forEach(storage -> storage.setMaxStorage(maxStorageCapacity));
        roadmapStorageRepository.saveAll(storages);
    }

    private RoadmapStorage createRoadmapStorage(String roadmapId, String ownerId, long maxStorage) {
        log.info("Creating RoadmapStorage for roadmapId={} ownerId={} maxStorage={}bytes", roadmapId, ownerId, maxStorage);
        RoadmapStorage storage = RoadmapStorage.builder()
                .ownerId(ownerId)
                .roadmapId(roadmapId)
                .maxStorage(maxStorage)
                .build();

        return roadmapStorageRepository.save(storage);
    }

    @Override
    public String uploadRoadmapFile(MultipartFile file, String roadmapId, String ownerId, String operationId) {
        return uploadRoadmapFile(file, roadmapId, ownerId, operationId, ignored -> {});
    }

    @Override
    public String uploadRoadmapFile(MultipartFile file, String roadmapId, String ownerId, String operationId,
                                    java.util.function.Consumer<String> periodResolved) {
        Long fileSize = file.getSize();
        var entitlement = paymentServiceClient.getUploadEntitlement(ownerId);
        String periodId = entitlement.periodId() == null ? "legacy" : entitlement.periodId();
        periodResolved.accept(periodId);
        long periodUsed = periodUsageRepository.findByOwnerIdAndPeriodId(ownerId, periodId)
                .map(StoragePeriodUsage::getPeriodUploadedBytes).orElse(0L);
        if (periodUsed + fileSize > entitlement.uploadBytesPerPeriod()) {
            throw new AppException(ErrorCode.STORAGE_LIMIT_EXCEEDED);
        }
        long currentPlanLimit = entitlement.uploadBytesPerPeriod();
        long totalStored = roadmapStorageRepository.findAllByOwnerId(ownerId).stream()
                .mapToLong(row -> row.getUsedStorage() == null ? 0 : row.getUsedStorage()).sum();
        if (maxTotalStorageBytes > 0 && totalStored + fileSize > maxTotalStorageBytes) {
            throw new AppException(ErrorCode.STORAGE_LIMIT_EXCEEDED);
        }

        RoadmapStorage storage = roadmapStorageRepository.findByRoadmapId(roadmapId)
                .orElseGet(() -> createRoadmapStorage(roadmapId, ownerId, currentPlanLimit));

        // The payment-service entitlement is the current source of truth, including after downgrade.
        String previousPeriodId = storage.getPeriodId();
        long previousPeriodUploaded = storage.getPeriodUploadedBytes() == null ? 0 : storage.getPeriodUploadedBytes();
        storage.setPeriodId(periodId);
        storage.setPeriodUploadQuotaBytes(currentPlanLimit);
        storage.setMaxStorage(currentPlanLimit);

        long newUsedStorage = (storage.getUsedStorage() == null ? 0 : storage.getUsedStorage()) + fileSize;

        long periodRoadmapUsed = java.util.Objects.equals(previousPeriodId, entitlement.periodId())
                ? previousPeriodUploaded : 0;
        if (periodRoadmapUsed + fileSize > entitlement.uploadBytesPerPeriod()) {
            throw new AppException(ErrorCode.STORAGE_LIMIT_EXCEEDED);
        }

        storage.setUsedStorage(newUsedStorage);
        storage.setTotalStoredBytes(newUsedStorage);
        storage.setPeriodUploadedBytes(periodRoadmapUsed + fileSize);
        storage.setFileCount((storage.getFileCount() == null ? 0 : storage.getFileCount()) + 1);

        roadmapStorageRepository.save(storage);
        String usageId = ownerId + "|" + periodId;
        StoragePeriodUsage usage = periodUsageRepository.findByOwnerIdAndPeriodId(ownerId, periodId)
                .orElseGet(() -> StoragePeriodUsage.builder().id(usageId).ownerId(ownerId).periodId(periodId).build());
        usage.setPeriodUploadedBytes(Math.addExact(usage.getPeriodUploadedBytes(), fileSize));
        periodUsageRepository.save(usage);
        try {
            paymentServiceClient.mutateUploadReservation(ownerId, entitlement.periodId(), operationId, "reserve", fileSize);
        } catch (RuntimeException failure) {
            if (failure instanceof AppException app && app.getErrorCode() == ErrorCode.STORAGE_LIMIT_EXCEEDED) {
                rollbackFailedRoadmapUpload(fileSize, roadmapId);
                usage.setPeriodUploadedBytes(Math.max(0, usage.getPeriodUploadedBytes() - fileSize));
                periodUsageRepository.save(usage);
                throw failure;
            }
            try {
                paymentServiceClient.mutateUploadReservation(ownerId, entitlement.periodId(), operationId, "reserve", fileSize);
                return periodId;
            } catch (RuntimeException retryFailure) {
                if (retryFailure != failure) failure.addSuppressed(retryFailure);
                rollbackFailedRoadmapUpload(fileSize, roadmapId);
                usage.setPeriodUploadedBytes(Math.max(0, usage.getPeriodUploadedBytes() - fileSize));
                periodUsageRepository.save(usage);
                try {
                    paymentServiceClient.mutateUploadReservation(ownerId, entitlement.periodId(), operationId, "release", fileSize);
                } catch (RuntimeException releaseFailure) {
                    failure.addSuppressed(releaseFailure);
                }
                throw failure;
            }
        }
        return periodId;
    }

    @Override
    public void rollbackFailedRoadmapUpload(long fileSize, String roadmapId) {
        roadmapStorageRepository.findByRoadmapId(roadmapId).ifPresent(storage -> {
            storage.setUsedStorage(Math.max(0, (storage.getUsedStorage() == null ? 0 : storage.getUsedStorage()) - fileSize));
            storage.setTotalStoredBytes(storage.getUsedStorage());
            storage.setPeriodUploadedBytes(Math.max(0, (storage.getPeriodUploadedBytes() == null ? 0 : storage.getPeriodUploadedBytes()) - fileSize));
            storage.setFileCount(Math.max(0, (storage.getFileCount() == null ? 0 : storage.getFileCount()) - 1));
            roadmapStorageRepository.save(storage);
        });
    }

    public void rollbackFailedRoadmapUpload(long fileSize, String roadmapId, String ownerId, String periodId, String operationId) {
        rollbackFailedRoadmapUpload(fileSize, roadmapId);
        periodUsageRepository.findByOwnerIdAndPeriodId(ownerId, periodId == null ? "legacy" : periodId)
                .ifPresent(usage -> {
                    usage.setPeriodUploadedBytes(Math.max(0, usage.getPeriodUploadedBytes() - fileSize));
                    periodUsageRepository.save(usage);
                });
        paymentServiceClient.mutateUploadReservation(ownerId, periodId, operationId, "release", fileSize);
    }

    @Override
    public void commitRoadmapUpload(String ownerId, String periodId, String operationId, long fileSize) {
        paymentServiceClient.mutateUploadReservation(ownerId, periodId, operationId, "commit", fileSize);
    }

    @Override
    public void releaseRoadmapUpload(String ownerId, String periodId, String operationId, long fileSize) {
        paymentServiceClient.mutateUploadReservation(ownerId, periodId, operationId, "release", fileSize);
    }

    @Override
    public void deleteRoadmapFile(Long fileSize, String roadmapId) {
        RoadmapStorage storage = roadmapStorageRepository.findByRoadmapId(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_STORAGE_NOT_FOUND));

        Long previousStorage = storage.getUsedStorage();
        Integer previousFileCount = storage.getFileCount() == null ? 0 : storage.getFileCount();

        Long updatedStorage = Math.max(0, previousStorage - fileSize);
        Integer updatedFileCount = Math.max(0, previousFileCount - 1);

        storage.setUsedStorage(updatedStorage);
        storage.setTotalStoredBytes(updatedStorage);
        storage.setFileCount(updatedFileCount);

        log.info(
                "Deleted file from roadmap storage. roadmapId={}, fileSize={}, usedStorage={} -> {}, fileCount={} -> {}",
                roadmapId,
                fileSize,
                previousStorage,
                updatedStorage,
                previousFileCount,
                updatedFileCount
        );

        roadmapStorageRepository.save(storage);
    }
}
