package com.autocrawler.catalogconsumer.repository;

import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PartRepository extends JpaRepository<PartEntity, String> {
    @Query("select p from PartEntity p where (:q = '' or lower(p.canonicalName) like lower(concat('%', :q, '%')) or lower(coalesce(p.brand, '')) like lower(concat('%', :q, '%')) or lower(coalesce(p.category, '')) like lower(concat('%', :q, '%'))) order by p.updatedAt desc")
    List<PartEntity> search(@Param("q") String q, Pageable pageable);

    List<PartEntity> findByLastImportRunId(java.util.UUID importRunId);
}
