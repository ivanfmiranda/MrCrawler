package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.ImportRunEntity;
import com.autocrawler.catalogconsumer.domain.enums.ImportRunStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ImportRunRepository extends JpaRepository<ImportRunEntity, UUID> {
    List<ImportRunEntity> findTop20ByOrderByStartedAtDesc();
    List<ImportRunEntity> findByStatusOrderByStartedAtDesc(ImportRunStatus status);
}
