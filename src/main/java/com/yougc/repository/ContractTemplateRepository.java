package com.yougc.repository;

import com.yougc.entity.ContractTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ContractTemplateRepository extends JpaRepository<ContractTemplate, UUID> {

    List<ContractTemplate> findByActiveTrueOrderByCodeAscLanguageAsc();

    List<ContractTemplate> findAllByOrderByCodeAscLanguageAsc();

    boolean existsByCodeAndLanguage(String code, String language);
}
