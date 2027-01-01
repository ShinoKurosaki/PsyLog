package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

data class Attachment(
    val id: EntityId,
    val ownerType: String,
    val ownerId: EntityId,
    val fileName: String,
    val mimeType: String? = null,
    val storagePath: String,
    val byteSize: Long,
    val sha256: String? = null,
    val createdAt: RecordedTime
)
