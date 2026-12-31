package com.hope.trading.news.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AnnouncementStateRepository extends JpaRepository<AnnouncementStateEntity, UUID> {
    List<AnnouncementStateEntity> findBySourceNameAndExternalIdIn(String sourceName, Collection<String> externalIds);

    boolean existsBySourceNameAndReconstructedTrue(String sourceName);
}
