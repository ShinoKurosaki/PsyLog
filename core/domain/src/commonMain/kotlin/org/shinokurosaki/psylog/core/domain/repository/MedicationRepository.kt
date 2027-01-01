package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance

interface MedicationRepository {
    suspend fun getById(id: EntityId): MedicationInstance?
    suspend fun getAll(): List<MedicationInstance>
    suspend fun insert(medication: MedicationInstance)
    suspend fun update(medication: MedicationInstance)
}
