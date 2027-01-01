package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

data class AuditEvent(
    val id: EntityId,
    val entityType: String,
    val entityId: EntityId,
    val action: String,
    val payload: String?,
    val createdAt: RecordedTime
)
