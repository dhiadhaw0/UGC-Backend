package com.yougc.service;

import com.yougc.dto.AdminUserDtos.BatchVerifyCreatorsRequest;
import com.yougc.dto.AdminUserDtos.BatchVerifyCreatorsResult;
import com.yougc.dto.AdminUserDtos.BatchVerifyOutcome;
import com.yougc.dto.Views.AdminCreatorView;
import com.yougc.exception.ApiException;
import com.yougc.exception.BusinessRuleException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.IllegalStateTransitionException;
import com.yougc.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/**
 * Vérification de créateurs par lot. Chaque créateur est décidé dans <b>sa propre transaction</b> (via
 * {@link CreatorVerificationService#decide}) : un refus n'empêche pas les autres, et chaque résultat est rapporté.
 * Cette classe n'est volontairement pas transactionnelle.
 */
@Service
public class CreatorBatchVerificationService {

    private static final Logger log = LoggerFactory.getLogger(CreatorBatchVerificationService.class);

    private final CreatorVerificationService verification;

    public CreatorBatchVerificationService(CreatorVerificationService verification) {
        this.verification = verification;
    }

    public BatchVerifyCreatorsResult verify(BatchVerifyCreatorsRequest request, UUID adminUserId) {
        List<BatchVerifyOutcome> results = new ArrayList<>();
        int ok = 0;
        for (UUID id : new LinkedHashSet<>(request.creatorIds())) {
            try {
                AdminCreatorView view = verification.decide(id, request.decision(), adminUserId, request.reason());
                results.add(new BatchVerifyOutcome(id, true, null, view.verificationStatus()));
                ok++;
            } catch (ResourceNotFoundException e) {
                results.add(new BatchVerifyOutcome(id, false, "NOT_FOUND", null));
            } catch (IllegalStateTransitionException e) {
                results.add(new BatchVerifyOutcome(id, false, "ILLEGAL_STATE_TRANSITION", null));
            } catch (BusinessRuleException e) {
                results.add(new BatchVerifyOutcome(id, false, e.getCode(), null));
            } catch (ConflictException e) {
                results.add(new BatchVerifyOutcome(id, false, e.getCode(), null));
            } catch (ApiException e) {
                results.add(new BatchVerifyOutcome(id, false, e.getCode(), null));
            } catch (RuntimeException e) {
                log.warn("Batch verification of creator {} failed: {}", id, e.getMessage());
                results.add(new BatchVerifyOutcome(id, false, "INTERNAL_ERROR", null));
            }
        }
        return new BatchVerifyCreatorsResult(ok, results.size() - ok, results);
    }
}
