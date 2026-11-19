package com.yougc.util;

import com.yougc.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import java.util.Set;

/** Pagination sûre : seuls les champs de tri autorisés sont acceptés (sinon 400, jamais une erreur 500). */
public final class PageRequests {

    private PageRequests() {
    }

    /**
     * @param allowed     propriétés triables
     * @param defaultSort tri appliqué quand le client n'en demande aucun
     * @param tieBreaker  propriété ajoutée en dernier pour une pagination stable
     */
    public static Pageable sanitize(Pageable pageable, Set<String> allowed, Sort defaultSort, String tieBreaker) {
        Sort requested = pageable.getSort();
        Sort sort = requested.isUnsorted() ? defaultSort : requested;
        for (Sort.Order order : sort) {
            if (!allowed.contains(order.getProperty())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SORT",
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + allowed);
            }
        }
        if (tieBreaker != null && sort.getOrderFor(tieBreaker) == null) {
            sort = sort.and(Sort.by(tieBreaker));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
