package com.yougc.repository;

import com.yougc.entity.AuthToken;
import com.yougc.enums.AuthTokenType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AuthTokenRepository extends JpaRepository<AuthToken, UUID> {

    Optional<AuthToken> findByTokenHashAndType(String tokenHash, AuthTokenType type);

    /** Consommation atomique d'un jeton à usage unique. @return 1 si consommé par cet appel. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AuthToken t set t.usedAt = :now, t.updatedAt = :now where t.id = :id and t.usedAt is null")
    int markUsedIfUnused(@Param("id") UUID id, @Param("now") Instant now);

    /** Invalide les jetons encore actifs du même type (un seul jeton valide à la fois). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AuthToken t set t.usedAt = :now, t.updatedAt = :now "
            + "where t.userId = :userId and t.type = :type and t.usedAt is null")
    int invalidateActive(@Param("userId") UUID userId, @Param("type") AuthTokenType type, @Param("now") Instant now);
}
