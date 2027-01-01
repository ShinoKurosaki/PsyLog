package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Dose_record
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.AuditEvent
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class SqlDelightDoseRecordRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : DoseRecordRepository {

    private val queries get() = database.personalQueries

    override suspend fun getByMedication(medicationId: EntityId): List<DoseRecord> = withContext(dispatcher) {
        queries.selectDoseRecordsByMedication(medicationId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun getAll(): List<DoseRecord> = withContext(dispatcher) {
        queries.selectAllDoseRecords().executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(record: DoseRecord): Unit = withContext(dispatcher) {
        queries.insertDoseRecord(
            id = record.id.value,
            medication_instance_id = record.medicationInstanceId.value,
            plan_id = record.planId?.value,
            actual_dose_value = record.actualDose.value.raw,
            dose_unit = record.actualDose.unit,
            route = record.route.name,
            taken_at_millis = record.takenAt.epochMillis,
            taken_at_zone = record.takenAt.zoneId,
            recorded_at_millis = record.recordedAt.epochMillis,
            recorded_at_zone = record.recordedAt.zoneId,
            status = record.status.name,
            notes = encryptor?.encryptNullable(record.notes, AAD_NOTES) ?: record.notes
        )
    }

    override suspend fun correct(recordId: EntityId, corrected: DoseRecord): Unit = withContext(dispatcher) {
        val now = RecordedTime.now()
        database.transaction {
            queries.markDoseRecordCorrected(recordId.value)
            queries.insertDoseRecord(
                id = corrected.id.value,
                medication_instance_id = corrected.medicationInstanceId.value,
                plan_id = corrected.planId?.value,
                actual_dose_value = corrected.actualDose.value.raw,
                dose_unit = corrected.actualDose.unit,
                route = corrected.route.name,
                taken_at_millis = corrected.takenAt.epochMillis,
                taken_at_zone = corrected.takenAt.zoneId,
                recorded_at_millis = corrected.recordedAt.epochMillis,
                recorded_at_zone = corrected.recordedAt.zoneId,
                status = corrected.status.name,
                notes = encryptor?.encryptNullable(corrected.notes, AAD_NOTES) ?: corrected.notes
            )
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = "DOSE_RECORD",
                entity_id = recordId.value,
                action = "CORRECTED",
                payload = "replacementId=${corrected.id.value}",
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId
            )
        }
    }

    override suspend fun delete(recordId: EntityId): Unit = withContext(dispatcher) {
        val now = RecordedTime.now()
        database.transaction {
            queries.softDeleteDoseRecord(
                deleted_at_millis = now.epochMillis,
                id = recordId.value,
            )
            queries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = "DOSE_RECORD",
                entity_id = recordId.value,
                action = "DELETED",
                payload = null,
                created_at_millis = now.epochMillis,
                created_at_zone = now.zoneId,
            )
        }
    }

    suspend fun getAuditEventsForDoseRecord(recordId: EntityId): List<AuditEvent> = withContext(dispatcher) {
        queries.selectAuditEventsByEntity("DOSE_RECORD", recordId.value).executeAsList().map {
            AuditEvent(
                id = EntityId(it.id),
                entityType = it.entity_type,
                entityId = EntityId(it.entity_id),
                action = it.action,
                payload = it.payload,
                createdAt = RecordedTime(it.created_at_millis, it.created_at_zone)
            )
        }
    }

    private fun Dose_record.toDomain(): DoseRecord = DoseRecord(
        id = EntityId(id),
        medicationInstanceId = EntityId(medication_instance_id),
        planId = plan_id?.let(::EntityId),
        actualDose = Quantity(DecimalAmount(actual_dose_value), dose_unit),
        route = AdministrationRoute.valueOf(route),
        takenAt = RecordedTime(taken_at_millis, taken_at_zone),
        recordedAt = RecordedTime(recorded_at_millis, recorded_at_zone),
        status = DoseRecordStatus.valueOf(status),
        notes = encryptor?.decryptNullable(notes, AAD_NOTES) ?: notes
    )

    private companion object {
        const val AAD_NOTES = "dose_record:notes"
    }
}
