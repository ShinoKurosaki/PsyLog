package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.personal.Effect_record
import org.shinokurosaki.psylog.core.database.personal.Health_record
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.database.personal.Pk_curve
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.repository.EffectRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.HealthRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.PkCurveRepository
import org.shinokurosaki.psylog.core.security.FieldEncryptor

class SqlDelightEffectRecordRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : EffectRecordRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): EffectRecord? = withContext(dispatcher) {
        queries.selectEffectRecordById(id.value).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun getByMedication(medicationId: EntityId): List<EffectRecord> = withContext(dispatcher) {
        queries.selectEffectRecordsByMedication(medicationId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun getAll(): List<EffectRecord> = withContext(dispatcher) {
        queries.selectAllEffectRecords().executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(record: EffectRecord): Unit = withContext(dispatcher) {
        queries.insertEffectRecord(
            id = record.id.value,
            medication_instance_id = record.medicationInstanceId?.value,
            dose_record_id = record.doseRecordId?.value,
            observed_at_millis = record.observedAt.epochMillis,
            observed_at_zone = record.observedAt.zoneId,
            duration_minutes = record.durationMinutes?.toLong(),
            effect_category = record.category.name,
            description = encryptor?.encrypt(record.description, AAD_DESCRIPTION) ?: record.description,
            severity = record.severity?.toLong()
        )
    }

    override suspend fun delete(id: EntityId): Unit = withContext(dispatcher) {
        queries.softDeleteEffectRecord(RecordedTime.now().epochMillis, id.value)
    }

    private fun Effect_record.toDomain(): EffectRecord = EffectRecord(
        id = EntityId(id),
        medicationInstanceId = medication_instance_id?.let(::EntityId),
        doseRecordId = dose_record_id?.let(::EntityId),
        observedAt = RecordedTime(observed_at_millis, observed_at_zone),
        durationMinutes = duration_minutes?.toInt(),
        category = runCatching { ObservedEffectCategory.valueOf(effect_category) }
            .getOrDefault(ObservedEffectCategory.OTHER),
        description = encryptor?.decryptOrPlaintext(description, AAD_DESCRIPTION) ?: description,
        severity = severity?.toInt()
    )

    private companion object {
        const val AAD_DESCRIPTION = "effect_record:description"
    }
}

class SqlDelightHealthRecordRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val encryptor: FieldEncryptor? = null,
) : HealthRecordRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): HealthRecord? = withContext(dispatcher) {
        queries.selectHealthRecordById(id.value).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun getAll(): List<HealthRecord> = withContext(dispatcher) {
        queries.selectAllHealthRecords().executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(record: HealthRecord): Unit = withContext(dispatcher) {
        queries.insertHealthRecord(
            id = record.id.value,
            record_type = record.recordType.name,
            name = record.name,
            value_ = encryptor?.encrypt(record.value, AAD_VALUE) ?: record.value,
            unit = record.unit,
            measured_at_millis = record.measuredAt.epochMillis,
            measured_at_zone = record.measuredAt.zoneId,
            notes = encryptor?.encryptNullable(record.notes, AAD_NOTES) ?: record.notes
        )
    }

    override suspend fun delete(id: EntityId): Unit = withContext(dispatcher) {
        queries.softDeleteHealthRecord(RecordedTime.now().epochMillis, id.value)
    }

    private fun Health_record.toDomain(): HealthRecord = HealthRecord(
        id = EntityId(id),
        recordType = runCatching { HealthRecordType.valueOf(record_type) }
            .getOrDefault(HealthRecordType.OTHER),
        name = name,
        value = encryptor?.decryptOrPlaintext(value_, AAD_VALUE) ?: value_,
        unit = unit,
        measuredAt = RecordedTime(measured_at_millis, measured_at_zone),
        notes = encryptor?.decryptNullable(notes, AAD_NOTES) ?: notes
    )

    private companion object {
        const val AAD_VALUE = "health_record:value"
        const val AAD_NOTES = "health_record:notes"
    }
}

class SqlDelightPkCurveRepository(
    private val database: PersonalDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : PkCurveRepository {

    private val queries get() = database.personalQueries

    override suspend fun getById(id: EntityId): PkCurveSnapshot? = withContext(dispatcher) {
        queries.selectPkCurveById(id.value).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun getByMedication(medicationId: EntityId): List<PkCurveSnapshot> = withContext(dispatcher) {
        queries.selectPkCurvesByMedication(medicationId.value).executeAsList().map { it.toDomain() }
    }

    override suspend fun getAll(): List<PkCurveSnapshot> = withContext(dispatcher) {
        queries.selectAllPkCurves().executeAsList().map { it.toDomain() }
    }

    override suspend fun insert(snapshot: PkCurveSnapshot): Unit = withContext(dispatcher) {
        queries.insertPkCurve(
            id = snapshot.id.value,
            medication_instance_id = snapshot.medicationInstanceId.value,
            tier = snapshot.tier.name,
            confidence_badge = snapshot.confidenceBadge,
            concentration_unit = snapshot.concentrationUnit,
            cmax = snapshot.cmax,
            tmax_hours = snapshot.tmaxHours,
            ctrough = snapshot.ctrough,
            auc_window = snapshot.aucWindow,
            css_avg = snapshot.cssAvg,
            accumulation_ratio = snapshot.accumulationRatio,
            payload_json = snapshot.payloadJson,
            generated_at_millis = snapshot.generatedAt.epochMillis,
            generated_at_zone = snapshot.generatedAt.zoneId
        )
    }

    override suspend fun delete(id: EntityId): Unit = withContext(dispatcher) {
        queries.softDeletePkCurve(RecordedTime.now().epochMillis, id.value)
    }

    private fun Pk_curve.toDomain(): PkCurveSnapshot = PkCurveSnapshot(
        id = EntityId(id),
        medicationInstanceId = EntityId(medication_instance_id),
        tier = runCatching { PkConfidenceTier.valueOf(tier) }
            .getOrDefault(PkConfidenceTier.HALF_LIFE_APPROX),
        confidenceBadge = confidence_badge,
        concentrationUnit = concentration_unit,
        cmax = cmax,
        tmaxHours = tmax_hours,
        ctrough = ctrough,
        aucWindow = auc_window,
        cssAvg = css_avg,
        accumulationRatio = accumulation_ratio,
        payloadJson = payload_json,
        generatedAt = RecordedTime(generated_at_millis, generated_at_zone)
    )
}
