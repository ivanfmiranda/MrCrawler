package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.GateResultEntity;
import com.autocrawler.catalogconsumer.domain.enums.GateTarget;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GateResultRepository extends JpaRepository<GateResultEntity, UUID> {
    Optional<GateResultEntity> findTopByOrderByCreatedAtDesc();
    Optional<GateResultEntity> findByImportRunIdAndTarget(UUID importRunId, GateTarget target);
}
