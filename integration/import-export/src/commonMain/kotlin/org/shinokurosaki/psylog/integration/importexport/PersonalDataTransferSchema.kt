package org.shinokurosaki.psylog.integration.importexport

import kotlinx.serialization.Serializable

@Serializable
data class PersonalDataBundle(
    val schemaVersion: Int = 1,
    val exportedAtEpochMillis: Long,
    val exportedAtZoneId: String,
    val medications: List<MedicationDto> = emptyList(),
    val plans: List<MedicationPlanDto> = emptyList(),
    val doseRecords: List<DoseRecordDto> = emptyList(),
    val userPkProfiles: List<UserPkProfileDto> = emptyList(),
    val pkObservations: List<PkObservationDto> = emptyList(),
    val pkCurves: List<PkCurveSnapshotDto> = emptyList(),
    val effectRecords: List<EffectRecordDto> = emptyList(),
    val healthRecords: List<HealthRecordDto> = emptyList(),
    val reports: List<ReportBundleDto> = emptyList()
)

@Serializable
data class MedicationDto(
    val id: String,
    val catalogDrugId: String? = null,
    val displayName: String,
    val ingredientSnapshot: String? = null,
    val strengthValue: String? = null,
    val strengthUnit: String? = null,
    val dosageForm: String? = null,
    val createdAtMillis: Long,
    val createdAtZone: String,
    val status: String
)

@Serializable
data class PlanScheduleDto(
    val type: String = "DAILY_TIMES",
    val dailyTimes: List<String> = emptyList(),
    val intervalDays: Int = 1,
    val intervalHours: Double? = null,
    val reminderEnabled: Boolean = true,
    val leadMinutes: Int = 0
)

@Serializable
data class PlanRevisionDto(
    val id: String,
    val revisionNumber: Int,
    val plannedDoseValue: String,
    val plannedDoseUnit: String,
    val route: String,
    val scheduleSummary: String,
    val schedule: PlanScheduleDto? = null,
    val notes: String? = null,
    val createdAtMillis: Long,
    val createdAtZone: String
)

@Serializable
data class MedicationPlanDto(
    val id: String,
    val medicationInstanceId: String,
    val status: String,
    val startAtMillis: Long,
    val startAtZone: String,
    val endAtMillis: Long? = null,
    val endAtZone: String? = null,
    val revisions: List<PlanRevisionDto> = emptyList()
)

@Serializable
data class DoseRecordDto(
    val id: String,
    val medicationInstanceId: String,
    val planId: String? = null,
    val actualDoseValue: String,
    val doseUnit: String,
    val route: String,
    val takenAtMillis: Long,
    val takenAtZone: String,
    val recordedAtMillis: Long,
    val recordedAtZone: String,
    val status: String,
    val notes: String? = null
)

@Serializable
data class UserPkProfileDto(
    val id: String,
    val medicationInstanceId: String,
    val route: String,
    val formulation: String? = null,
    val v1Liters: Double? = null,
    val clLitersPerHour: Double? = null,
    val v2Liters: Double? = null,
    val q2LitersPerHour: Double? = null,
    val v3Liters: Double? = null,
    val q3LitersPerHour: Double? = null,
    val isApparentOverF: Boolean = true,
    val absorptionModel: String = "FIRST_ORDER",
    val kaPerHour: Double? = null,
    val bioavailabilityF: Double? = null,
    val lagTimeHours: Double? = null,
    val infusionDurationHours: Double? = null,
    val transitCount: Int? = null,
    val transitRatePerHour: Double? = null,
    val halfLifeHours: Double? = null,
    val tmaxHours: Double? = null,
    val referenceDoseMg: Double? = null,
    val referenceCmax: Double? = null,
    val referenceAucInf: Double? = null,
    val concentrationUnit: String = "ng/mL",
    val clCvPercent: Double? = null,
    val v1CvPercent: Double? = null,
    val referenceWeightKg: Double = 70.0,
    val notes: String? = null,
    val updatedAtMillis: Long,
    val updatedAtZone: String
)

@Serializable
data class PkObservationDto(
    val id: String,
    val medicationInstanceId: String,
    val doseRecordId: String? = null,
    val concentrationValue: String,
    val concentrationUnit: String,
    val sampledAtMillis: Long,
    val sampledAtZone: String,
    val notes: String? = null
)

@Serializable
data class PkCurveSnapshotDto(
    val id: String,
    val medicationInstanceId: String,
    val tier: String,
    val confidenceBadge: String,
    val concentrationUnit: String,
    val cmax: Double,
    val tmaxHours: Double,
    val ctrough: Double? = null,
    val aucWindow: Double,
    val cssAvg: Double? = null,
    val accumulationRatio: Double? = null,
    val payloadJson: String? = null,
    val generatedAtMillis: Long,
    val generatedAtZone: String
)

@Serializable
data class EffectRecordDto(
    val id: String,
    val medicationInstanceId: String? = null,
    val doseRecordId: String? = null,
    val observedAtMillis: Long,
    val observedAtZone: String,
    val durationMinutes: Int? = null,
    val category: String,
    val description: String,
    val severity: Int? = null
)

@Serializable
data class HealthRecordDto(
    val id: String,
    val recordType: String,
    val name: String,
    val value: String,
    val unit: String? = null,
    val measuredAtMillis: Long,
    val measuredAtZone: String,
    val notes: String? = null
)

@Serializable
data class ReportRevisionDto(
    val id: String,
    val revisionNumber: Int,
    val markdownContent: String,
    val snapshotManifest: String? = null,
    val createdAtMillis: Long,
    val createdAtZone: String
)

@Serializable
data class ReportBundleDto(
    val id: String,
    val title: String,
    val visibility: String,
    val createdAtMillis: Long,
    val createdAtZone: String,
    val updatedAtMillis: Long,
    val updatedAtZone: String,
    val revisions: List<ReportRevisionDto> = emptyList()
)
