package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.VehicleCompatibilityEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VehicleCompatibilityRepository extends JpaRepository<VehicleCompatibilityEntity, String> {
    List<VehicleCompatibilityEntity> findByPartId(String partId);
    void deleteByPartId(String partId);
}
