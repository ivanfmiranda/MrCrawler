package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.RawRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RawRecordRepository extends JpaRepository<RawRecordEntity, UUID> {
    List<RawRecordEntity> findByImportRunId(UUID importRunId);
}
