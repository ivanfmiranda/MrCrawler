package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.DatasetVersionEntity;
import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface DatasetVersionRepository extends JpaRepository<DatasetVersionEntity, UUID> {
    Optional<DatasetVersionEntity> findByDatasetNameIgnoreCaseAndDatasetVersionAndMode(String datasetName, int datasetVersion, DatasetMode mode);
}
