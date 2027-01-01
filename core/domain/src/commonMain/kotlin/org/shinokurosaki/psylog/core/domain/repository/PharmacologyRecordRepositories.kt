package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot

interface EffectRecordRepository {
    suspend fun getById(id: EntityId): EffectRecord?
    suspend fun getByMedication(medicationId: EntityId): List<EffectRecord>
    suspend fun getAll(): List<EffectRecord>
    suspend fun insert(record: EffectRecord)
    suspend fun delete(id: EntityId)
}

interface HealthRecordRepository {
    suspend fun getById(id: EntityId): HealthRecord?
    suspend fun getAll(): List<HealthRecord>
    suspend fun insert(record: HealthRecord)
    suspend fun delete(id: EntityId)
}

interface PkCurveRepository {
    suspend fun getById(id: EntityId): PkCurveSnapshot?
    suspend fun getByMedication(medicationId: EntityId): List<PkCurveSnapshot>
    suspend fun getAll(): List<PkCurveSnapshot>
    suspend fun insert(snapshot: PkCurveSnapshot)
    suspend fun delete(id: EntityId)
}
