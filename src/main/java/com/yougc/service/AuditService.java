package com.yougc.service;

import com.yougc.dto.AdminDtos.AuditLogView;
import com.yougc.dto.PageResponse;
import com.yougc.entity.AuditLog;
import com.yougc.repository.AuditLogRepository;
import com.yougc.util.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Journal d'audit des actions sensibles de l'administration (dans la transaction de l'action : tout ou rien). */
@Service
public class AuditService {

    private static final Set<String> SORTABLE = Set.of("createdAt");

    private final AuditLogRepository logs;

    public AuditService(AuditLogRepository logs) {
        this.logs = logs;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actorId, String action, String entityType, UUID entityId, Map<String, Object> before,
                       Map<String, Object> after) {
        logs.save(new AuditLog(actorId, action, entityType, entityId, before, after, currentIp()));
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogView> list(String entityType, UUID entityId, Pageable pageable) {
        Pageable safe = PageRequests.sanitize(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"), "id");
        var page = entityType == null ? logs.findAll(safe)
                : entityId == null ? logs.findByEntityType(entityType, safe) : logs.findByEntityTypeAndEntityId(entityType, entityId, safe);
        return PageResponse.from(page, l -> new AuditLogView(l.getId(), l.getActorId(), l.getAction(), l.getEntityType(),
                l.getEntityId(), l.getBefore(), l.getAfter(), l.getCreatedAt()));
    }

    private static String currentIp() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest().getRemoteAddr() : null;
    }
}
