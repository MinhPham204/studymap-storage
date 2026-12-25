package com.memap.storage.repository;

import com.memap.storage.entity.UploadOperation;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UploadOperationRepository extends MongoRepository<UploadOperation, String> {
  java.util.List<UploadOperation> findByStateIn(java.util.Collection<UploadOperation.State> states);
}
