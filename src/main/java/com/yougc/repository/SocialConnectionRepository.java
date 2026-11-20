package com.yougc.repository;

import com.yougc.entity.SocialConnection;
import com.yougc.enums.SocialPlatform;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SocialConnectionRepository extends JpaRepository<SocialConnection, UUID> {

    Optional<SocialConnection> findByCreatorIdAndPlatform(UUID creatorId, SocialPlatform platform);

    List<SocialConnection> findByCreatorIdOrderByPlatformAsc(UUID creatorId);
}
