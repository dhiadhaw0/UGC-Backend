package com.yougc.repository;

import com.yougc.entity.Testimonial;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TestimonialRepository extends JpaRepository<Testimonial, UUID> {

    List<Testimonial> findByLanguageAndPublishedTrueOrderBySortOrderAscPublishedAtDesc(String language);

    List<Testimonial> findAllByOrderByLanguageAscSortOrderAscCreatedAtDesc();
}
