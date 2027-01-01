package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.AuditEvent

interface AuditRepository {
    suspend fun getByEntity(entityType: String, entityId: EntityId): List<AuditEvent>
    suspend fun getRecent(limit: Int = 50): List<AuditEvent>
}
