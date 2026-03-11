package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.PartCodeEntity;
import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PartCodeRepository extends JpaRepository<PartCodeEntity, String> {
    List<PartCodeEntity> findByPartId(String partId);
    List<PartCodeEntity> findByPartIdIn(List<String> partIds);
    long countByPartIdAndTypeIn(String partId, List<CodeType> types);
    void deleteByPartId(String partId);
}
