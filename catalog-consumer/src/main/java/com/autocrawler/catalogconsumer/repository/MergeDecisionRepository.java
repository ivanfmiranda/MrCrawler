package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.MergeDecisionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MergeDecisionRepository extends JpaRepository<MergeDecisionEntity, UUID> {
    List<MergeDecisionEntity> findByImportRunId(UUID importRunId);
    void deleteByImportRunId(UUID importRunId);
}
