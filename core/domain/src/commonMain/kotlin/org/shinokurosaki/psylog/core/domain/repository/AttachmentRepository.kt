package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.Attachment

interface AttachmentRepository {
    suspend fun getByOwner(ownerType: String, ownerId: EntityId): List<Attachment>
    suspend fun insert(attachment: Attachment)
    suspend fun softDelete(id: EntityId)
}
