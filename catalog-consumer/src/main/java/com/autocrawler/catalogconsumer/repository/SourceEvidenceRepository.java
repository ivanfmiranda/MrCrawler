package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.SourceEvidenceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SourceEvidenceRepository extends JpaRepository<SourceEvidenceEntity, UUID> {
    List<SourceEvidenceEntity> findByPartIdOrderByCreatedAtDesc(String partId);
    void deleteByImportRunId(java.util.UUID importRunId);
    void deleteByPartId(String partId);
}
