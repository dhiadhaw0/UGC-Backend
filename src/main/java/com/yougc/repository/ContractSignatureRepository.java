package com.yougc.repository;

import com.yougc.entity.ContractSignature;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ContractSignatureRepository extends JpaRepository<ContractSignature, UUID> {

    List<ContractSignature> findByContractIdOrderBySignedAtAsc(UUID contractId);

    List<ContractSignature> findByContractIdIn(Collection<UUID> contractIds);

    boolean existsByContractIdAndRole(UUID contractId, String role);
}
