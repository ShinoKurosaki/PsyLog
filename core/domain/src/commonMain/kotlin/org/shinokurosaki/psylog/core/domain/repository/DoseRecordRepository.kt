package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.DoseRecord

interface DoseRecordRepository {
    suspend fun getByMedication(medicationId: EntityId): List<DoseRecord>
    suspend fun getAll(): List<DoseRecord>
    suspend fun insert(record: DoseRecord)
    suspend fun correct(recordId: EntityId, corrected: DoseRecord)
    suspend fun delete(recordId: EntityId)
}
