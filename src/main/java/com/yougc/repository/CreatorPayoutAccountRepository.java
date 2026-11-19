package com.yougc.repository;

import com.yougc.entity.CreatorPayoutAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorPayoutAccountRepository extends JpaRepository<CreatorPayoutAccount, UUID> {

    Optional<CreatorPayoutAccount> findByCreatorId(UUID creatorId);

    Optional<CreatorPayoutAccount> findByStripeAccountId(String stripeAccountId);

    /** Parmi ces créateurs, ceux dont le compte Connect peut recevoir des virements. */
    @Query("select a.creatorId from CreatorPayoutAccount a where a.creatorId in :creatorIds and a.payoutsEnabled = true")
    List<UUID> findPayableCreatorIds(@Param("creatorIds") Collection<UUID> creatorIds);
}
