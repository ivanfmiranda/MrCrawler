package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.PartDimensionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PartDimensionRepository extends JpaRepository<PartDimensionEntity, UUID> {
    Optional<PartDimensionEntity> findByPartId(String partId);
    List<PartDimensionEntity> findByPartIdIn(List<String> partIds);
    void deleteByPartId(String partId);
}
