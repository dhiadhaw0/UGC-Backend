package com.yougc.repository;

import com.yougc.entity.ContentPage;
import com.yougc.enums.ContentKind;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContentPageRepository extends JpaRepository<ContentPage, UUID> {

    List<ContentPage> findByKindAndPublishedTrueOrderBySortOrderAscPublishedAtDesc(ContentKind kind);

    Optional<ContentPage> findByKindAndSlugAndLanguageAndPublishedTrue(ContentKind kind, String slug, String language);

    List<ContentPage> findAllByOrderByKindAscSlugAscLanguageAsc();

    List<ContentPage> findByKindOrderBySlugAscLanguageAsc(ContentKind kind);

    boolean existsByKindAndSlugAndLanguage(ContentKind kind, String slug, String language);
}
