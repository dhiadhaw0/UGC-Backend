package com.yougc.repository;

import com.yougc.entity.DeliveryFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface DeliveryFileRepository extends JpaRepository<DeliveryFile, UUID> {

    List<DeliveryFile> findByDeliveryIdInOrderByUploadedAtAsc(Collection<UUID> deliveryIds);

    boolean existsByStorageKey(String storageKey);
}
