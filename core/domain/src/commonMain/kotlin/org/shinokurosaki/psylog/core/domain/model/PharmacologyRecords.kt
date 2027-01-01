package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

enum class ObservedEffectCategory {
    THERAPEUTIC,
    SUBJECTIVE,
    ADVERSE,
    WITHDRAWAL,
    OTHER
}

data class EffectRecord(
    val id: EntityId,
    val medicationInstanceId: EntityId? = null,
    val doseRecordId: EntityId? = null,
    val observedAt: RecordedTime,
    val durationMinutes: Int? = null,
    val category: ObservedEffectCategory,
    val description: String,
    val severity: Int? = null
)

enum class HealthRecordType {
    LAB,
    VITAL,
    SYMPTOM_SCORE,
    OTHER
}

data class HealthRecord(
    val id: EntityId,
    val recordType: HealthRecordType,
    val name: String,
    val value: String,
    val unit: String? = null,
    val measuredAt: RecordedTime,
    val notes: String? = null
)

/**
 * Saved PK curve snapshot persisted in personal.sqlite so reports can cite {{pk-curve:<id>}}.
 */
data class PkCurveSnapshot(
    val id: EntityId,
    val medicationInstanceId: EntityId,
    val tier: PkConfidenceTier,
    val confidenceBadge: String,
    val concentrationUnit: String,
    val cmax: Double,
    val tmaxHours: Double,
    val ctrough: Double? = null,
    val aucWindow: Double,
    val cssAvg: Double? = null,
    val accumulationRatio: Double? = null,
    val payloadJson: String? = null,
    val generatedAt: RecordedTime
)
