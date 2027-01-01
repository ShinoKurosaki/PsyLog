package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Audit_event
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.domain.model.AuditEvent
import org.shinokurosaki.psylog.core.domain.repository.AuditRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class SqlDelightAuditRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : AuditRepository {

    private val queries get() = database.personalQueries

    override suspend fun getByEntity(entityType: String, entityId: EntityId): List<AuditEvent> =
        withContext(dispatcher) {
            queries.selectAuditEventsByEntity(entityType, entityId.value).executeAsList().map { it.toDomain() }
        }

    override suspend fun getRecent(limit: Int): List<AuditEvent> = withContext(dispatcher) {
        queries.selectRecentAuditEvents(limit.coerceAtLeast(1).toLong()).executeAsList().map { it.toDomain() }
    }

    private fun Audit_event.toDomain(): AuditEvent = AuditEvent(
        id = EntityId(id),
        entityType = entity_type,
        entityId = EntityId(entity_id),
        action = action,
        payload = encryptor?.decryptNullable(payload, AAD_PAYLOAD) ?: payload,
        createdAt = RecordedTime(created_at_millis, created_at_zone)
    )

    private companion object {
        const val AAD_PAYLOAD = "audit_event:payload"
    }
}
