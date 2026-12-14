package com.spendwise.group;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spendwise.group.GroupEntities.AuditEntry;
import com.spendwise.group.GroupRepositories.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** FR-22: журнал змін групових транзакцій. Записується в тій самій транзакції, що й зміна. */
@Service
public class AuditService {

    private final AuditRepository repository;
    private final ObjectMapper mapper;

    public AuditService(AuditRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void log(UUID groupId, UUID actorId, String action, String entityType, UUID entityId, String summary,
                    Object details) {
        log(groupId, actorId, action, entityType, entityId, summary, details, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void log(UUID groupId, UUID actorId, String action, String entityType, UUID entityId, String summary,
                    Object details, String dedupKey) {
        if (dedupKey != null && repository.existsByDedupKey(dedupKey)) {
            return;
        }
        String json = null;
        if (details != null) {
            try {
                json = mapper.writeValueAsString(details);
                if (json.length() > 9900) json = json.substring(0, 9900);
            } catch (Exception e) {
                json = null;
            }
        }
        repository.save(new AuditEntry(groupId, actorId, action, entityType, entityId, summary, json, dedupKey));
    }
}
