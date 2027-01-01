package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Attachment as DbAttachment
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.domain.model.Attachment
import org.shinokurosaki.psylog.core.domain.repository.AttachmentRepository

class SqlDelightAttachmentRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : AttachmentRepository {

    private val queries get() = database.personalQueries

    override suspend fun getByOwner(ownerType: String, ownerId: EntityId): List<Attachment> =
        withContext(dispatcher) {
            queries.selectAttachmentsByOwner(ownerType, ownerId.value).executeAsList().map { it.toDomain() }
        }

    override suspend fun insert(attachment: Attachment): Unit = withContext(dispatcher) {
        queries.insertAttachment(
            id = attachment.id.value,
            owner_type = attachment.ownerType,
            owner_id = attachment.ownerId.value,
            file_name = attachment.fileName,
            mime_type = attachment.mimeType,
            storage_path = attachment.storagePath,
            byte_size = attachment.byteSize,
            sha256 = attachment.sha256,
            created_at_millis = attachment.createdAt.epochMillis,
            created_at_zone = attachment.createdAt.zoneId
        )
    }

    override suspend fun softDelete(id: EntityId): Unit = withContext(dispatcher) {
        val now = RecordedTime.now()
        queries.softDeleteAttachment(
            deleted_at_millis = now.epochMillis,
            id = id.value
        )
    }

    private fun DbAttachment.toDomain(): Attachment = Attachment(
        id = EntityId(id),
        ownerType = owner_type,
        ownerId = EntityId(owner_id),
        fileName = file_name,
        mimeType = mime_type,
        storagePath = storage_path,
        byteSize = byte_size,
        sha256 = sha256,
        createdAt = RecordedTime(created_at_millis, created_at_zone)
    )
}
