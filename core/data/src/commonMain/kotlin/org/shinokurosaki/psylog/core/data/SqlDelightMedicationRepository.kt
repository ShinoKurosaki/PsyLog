package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Medication_instance
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository

class SqlDelightMedicationRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : MedicationRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): MedicationInstance? = withContext(dispatcher) {
        queries.selectMedicationById(id.value).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun getAll(): List<MedicationInstance> = withContext(dispatcher) {
        queries.selectAllMedications().executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(medication: MedicationInstance): Unit = withContext(dispatcher) {
        queries.insertMedication(
            id = medication.id.value,
            catalog_drug_id = medication.catalogDrugId?.value,
            display_name = medication.displayName,
            ingredient_snapshot = medication.ingredientSnapshot,
            strength_value = medication.strengthSnapshot?.value?.raw,
            strength_unit = medication.strengthSnapshot?.unit,
            dosage_form = medication.dosageForm,
            created_at_millis = medication.createdAt.epochMillis,
            created_at_zone = medication.createdAt.zoneId,
            status = medication.status.name
        )
    }

    override suspend fun update(medication: MedicationInstance): Unit = withContext(dispatcher) {
        queries.updateMedication(
            catalog_drug_id = medication.catalogDrugId?.value,
            display_name = medication.displayName,
            ingredient_snapshot = medication.ingredientSnapshot,
            strength_value = medication.strengthSnapshot?.value?.raw,
            strength_unit = medication.strengthSnapshot?.unit,
            dosage_form = medication.dosageForm,
            status = medication.status.name,
            id = medication.id.value
        )
    }

    private fun Medication_instance.toDomain(): MedicationInstance {
        val sv = strength_value
        val su = strength_unit
        val strength = if (sv != null && su != null) {
            Quantity(DecimalAmount(sv), su)
        } else {
            null
        }
        return MedicationInstance(
            id = EntityId(id),
            catalogDrugId = catalog_drug_id?.let(::EntityId),
            displayName = display_name,
            ingredientSnapshot = ingredient_snapshot,
            strengthSnapshot = strength,
            dosageForm = dosage_form,
            createdAt = RecordedTime(created_at_millis, created_at_zone),
            status = MedicationStatus.valueOf(status)
        )
    }
}
