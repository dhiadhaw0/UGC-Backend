package com.yougc.util;

import com.yougc.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRequestsTest {

    private static final Set<String> ALLOWED = Set.of("name", "createdAt");
    private static final Sort DEFAULT = Sort.by(Sort.Direction.DESC, "createdAt");

    @Test
    void defaultSortAndTieBreakerAreAppliedWhenNoSortIsRequested() {
        Pageable p = PageRequests.sanitize(PageRequest.of(2, 10), ALLOWED, DEFAULT, "id");

        assertThat(p.getPageNumber()).isEqualTo(2);
        assertThat(p.getPageSize()).isEqualTo(10);
        assertThat(p.getSort()).containsExactly(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
    }

    @Test
    void allowedRequestedSortIsKept() {
        Pageable p = PageRequests.sanitize(PageRequest.of(0, 5, Sort.by("name")), ALLOWED, DEFAULT, "id");

        assertThat(p.getSort()).containsExactly(Sort.Order.asc("name"), Sort.Order.asc("id"));
    }

    @Test
    void unknownSortPropertyIsABadRequest() {
        assertThatThrownBy(() -> PageRequests.sanitize(PageRequest.of(0, 5, Sort.by("passwordHash")), ALLOWED, DEFAULT, "id"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("INVALID_SORT"));
    }
}
