package com.memap.storage.repository;

import com.memap.storage.entity.StoragePeriodUsage;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface StoragePeriodUsageRepository extends MongoRepository<StoragePeriodUsage, String> {
    Optional<StoragePeriodUsage> findByOwnerIdAndPeriodId(String ownerId, String periodId);
}
