package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.database.personal.Pk_observation
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.repository.PkObservationRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class SqlDelightPkObservationRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : PkObservationRepository {

    private val queries get() = database.personalQueries

    override suspend fun getAll(): List<PkObservation> = withContext(dispatcher) {
        queries.selectAllPkObservations().executeAsList().map { it.toDomain() }
    }

    override suspend fun getByMedication(medicationId: EntityId): List<PkObservation> = withContext(dispatcher) {
        queries.selectPkObservationsByMedication(medicationId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(observation: PkObservation): Unit = withContext(dispatcher) {
        queries.insertPkObservation(
            id = observation.id.value,
            medication_instance_id = observation.medicationInstanceId.value,
            dose_record_id = observation.doseRecordId?.value,
            concentration_value = observation.concentration.value.raw,
            concentration_unit = observation.concentration.unit,
            sampled_at_millis = observation.sampledAt.epochMillis,
            sampled_at_zone = observation.sampledAt.zoneId,
            notes = encryptor?.encryptNullable(observation.notes, AAD_NOTES) ?: observation.notes
        )
    }

    override suspend fun delete(id: EntityId): Unit = withContext(dispatcher) {
        val now = RecordedTime.now()
        queries.softDeletePkObservation(
            deleted_at_millis = now.epochMillis,
            id = id.value
        )
    }

    private fun Pk_observation.toDomain(): PkObservation = PkObservation(
        id = EntityId(id),
        medicationInstanceId = EntityId(medication_instance_id),
        doseRecordId = dose_record_id?.let(::EntityId),
        concentration = Quantity(DecimalAmount(concentration_value), concentration_unit),
        sampledAt = RecordedTime(sampled_at_millis, sampled_at_zone),
        notes = encryptor?.decryptNullable(notes, AAD_NOTES) ?: notes
    )

    private companion object {
        const val AAD_NOTES = "pk_observation:notes"
    }
}
