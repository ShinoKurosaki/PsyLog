package org.shinokurosaki.psylog.integration.importexport

import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DailyClockTime
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecord
import org.shinokurosaki.psylog.core.domain.model.HealthRecordType
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.ObservedEffectCategory
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkConfidenceTier
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.PlanSchedule
import org.shinokurosaki.psylog.core.domain.model.PlanScheduleType
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.model.Report
import org.shinokurosaki.psylog.core.domain.model.ReportVisibility
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.EffectRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.HealthRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationPlanRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkCurveRepository
import org.shinokurosaki.psylog.core.domain.repository.PkObservationRepository
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository
import org.shinokurosaki.psylog.core.domain.repository.ReportRepository

data class PersonalImportReport(
    val medicationsImported: Int = 0,
    val plansImported: Int = 0,
    val doseRecordsImported: Int = 0,
    val pkProfilesImported: Int = 0,
    val pkObservationsImported: Int = 0,
    val pkCurvesImported: Int = 0,
    val effectRecordsImported: Int = 0,
    val healthRecordsImported: Int = 0,
    val reportsImported: Int = 0,
    val skippedDuplicates: Int = 0,
    val errors: List<String> = emptyList()
) {
    val totalImported: Int
        get() = medicationsImported + plansImported + doseRecordsImported + pkProfilesImported +
            pkObservationsImported + pkCurvesImported + effectRecordsImported + healthRecordsImported + reportsImported
}

class PersonalJsonExporterImporter(
    private val medicationRepository: MedicationRepository,
    private val medicationPlanRepository: MedicationPlanRepository,
    private val doseRecordRepository: DoseRecordRepository,
    private val pkProfileRepository: PkProfileRepository,
    private val pkObservationRepository: PkObservationRepository,
    private val pkCurveRepository: PkCurveRepository,
    private val effectRecordRepository: EffectRecordRepository,
    private val healthRecordRepository: HealthRecordRepository,
    private val reportRepository: ReportRepository
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun exportJson(): String {
        val now = RecordedTime.now()
        val medications = medicationRepository.getAll()
        val plans = medicationPlanRepository.getAll()
        val doses = doseRecordRepository.getAll()
        val observations = pkObservationRepository.getAll()
        val curves = pkCurveRepository.getAll()
        val effects = effectRecordRepository.getAll()
        val healths = healthRecordRepository.getAll()
        val reports = reportRepository.getAll()

        val userProfiles = medications.flatMap { med ->
            pkProfileRepository.getUserProfiles(med.id)
        }

        val planDtos = plans.map { plan ->
            val revs = medicationPlanRepository.getRevisions(plan.id)
                .sortedBy { it.revisionNumber }
                .map { rev ->
                    PlanRevisionDto(
                        id = rev.id.value,
                        revisionNumber = rev.revisionNumber,
                        plannedDoseValue = rev.plannedDose.value.raw,
                        plannedDoseUnit = rev.plannedDose.unit,
                        route = rev.route.name,
                        scheduleSummary = rev.scheduleSummary,
                        schedule = rev.schedule?.let { s ->
                            PlanScheduleDto(
                                type = s.type.name,
                                dailyTimes = s.dailyTimes.map { it.format() },
                                intervalDays = s.intervalDays,
                                intervalHours = s.intervalHours,
                                reminderEnabled = s.reminderEnabled,
                                leadMinutes = s.leadMinutes
                            )
                        },
                        notes = rev.notes,
                        createdAtMillis = rev.createdAt.epochMillis,
                        createdAtZone = rev.createdAt.zoneId
                    )
                }
            MedicationPlanDto(
                id = plan.id.value,
                medicationInstanceId = plan.medicationInstanceId.value,
                status = plan.status.name,
                startAtMillis = plan.startAt.epochMillis,
                startAtZone = plan.startAt.zoneId,
                endAtMillis = plan.endAt?.epochMillis,
                endAtZone = plan.endAt?.zoneId,
                revisions = revs
            )
        }

        val reportDtos = reports.map { rep ->
            val revs = reportRepository.getRevisions(rep.id)
                .sortedBy { it.revisionNumber }
                .map { rev ->
                    ReportRevisionDto(
                        id = rev.id.value,
                        revisionNumber = rev.revisionNumber,
                        markdownContent = rev.markdownContent,
                        snapshotManifest = rev.snapshotManifest,
                        createdAtMillis = rev.createdAt.epochMillis,
                        createdAtZone = rev.createdAt.zoneId
                    )
                }
            ReportBundleDto(
                id = rep.id.value,
                title = rep.title,
                visibility = rep.visibility.name,
                createdAtMillis = rep.createdAt.epochMillis,
                createdAtZone = rep.createdAt.zoneId,
                updatedAtMillis = rep.updatedAt.epochMillis,
                updatedAtZone = rep.updatedAt.zoneId,
                revisions = revs
            )
        }

        val bundle = PersonalDataBundle(
            schemaVersion = 1,
            exportedAtEpochMillis = now.epochMillis,
            exportedAtZoneId = now.zoneId,
            medications = medications.map { med ->
                MedicationDto(
                    id = med.id.value,
                    catalogDrugId = med.catalogDrugId?.value,
                    displayName = med.displayName,
                    ingredientSnapshot = med.ingredientSnapshot,
                    strengthValue = med.strengthSnapshot?.value?.raw,
                    strengthUnit = med.strengthSnapshot?.unit,
                    dosageForm = med.dosageForm,
                    createdAtMillis = med.createdAt.epochMillis,
                    createdAtZone = med.createdAt.zoneId,
                    status = med.status.name
                )
            },
            plans = planDtos,
            doseRecords = doses.map { d ->
                DoseRecordDto(
                    id = d.id.value,
                    medicationInstanceId = d.medicationInstanceId.value,
                    planId = d.planId?.value,
                    actualDoseValue = d.actualDose.value.raw,
                    doseUnit = d.actualDose.unit,
                    route = d.route.name,
                    takenAtMillis = d.takenAt.epochMillis,
                    takenAtZone = d.takenAt.zoneId,
                    recordedAtMillis = d.recordedAt.epochMillis,
                    recordedAtZone = d.recordedAt.zoneId,
                    status = d.status.name,
                    notes = d.notes
                )
            },
            userPkProfiles = userProfiles.mapNotNull { p ->
                val medId = p.medicationInstanceId ?: return@mapNotNull null
                UserPkProfileDto(
                    id = p.id.value,
                    medicationInstanceId = medId.value,
                    route = p.route.name,
                    formulation = p.formulation,
                    v1Liters = p.compartment.v1Liters,
                    clLitersPerHour = p.compartment.clLitersPerHour,
                    v2Liters = p.compartment.v2Liters,
                    q2LitersPerHour = p.compartment.q2LitersPerHour,
                    v3Liters = p.compartment.v3Liters,
                    q3LitersPerHour = p.compartment.q3LitersPerHour,
                    isApparentOverF = p.compartment.isApparentOverF,
                    absorptionModel = p.absorption.model.name,
                    kaPerHour = p.absorption.kaPerHour,
                    bioavailabilityF = p.absorption.bioavailabilityF,
                    lagTimeHours = p.absorption.lagTimeHours,
                    infusionDurationHours = p.absorption.infusionDurationHours,
                    transitCount = p.absorption.transitCount,
                    transitRatePerHour = p.absorption.transitRatePerHour,
                    halfLifeHours = p.nca.halfLifeHours,
                    tmaxHours = p.nca.tmaxHours,
                    referenceDoseMg = p.nca.referenceDoseMg,
                    referenceCmax = p.nca.referenceCmax,
                    referenceAucInf = p.nca.referenceAucInf,
                    concentrationUnit = p.nca.concentrationUnit,
                    clCvPercent = p.iiv?.clCvPercent,
                    v1CvPercent = p.iiv?.v1CvPercent,
                    referenceWeightKg = p.referenceWeightKg,
                    notes = p.notes,
                    updatedAtMillis = p.updatedAt.epochMillis,
                    updatedAtZone = p.updatedAt.zoneId
                )
            },
            pkObservations = observations.map { o ->
                PkObservationDto(
                    id = o.id.value,
                    medicationInstanceId = o.medicationInstanceId.value,
                    doseRecordId = o.doseRecordId?.value,
                    concentrationValue = o.concentration.value.raw,
                    concentrationUnit = o.concentration.unit,
                    sampledAtMillis = o.sampledAt.epochMillis,
                    sampledAtZone = o.sampledAt.zoneId,
                    notes = o.notes
                )
            },
            pkCurves = curves.map { c ->
                PkCurveSnapshotDto(
                    id = c.id.value,
                    medicationInstanceId = c.medicationInstanceId.value,
                    tier = c.tier.name,
                    confidenceBadge = c.confidenceBadge,
                    concentrationUnit = c.concentrationUnit,
                    cmax = c.cmax,
                    tmaxHours = c.tmaxHours,
                    ctrough = c.ctrough,
                    aucWindow = c.aucWindow,
                    cssAvg = c.cssAvg,
                    accumulationRatio = c.accumulationRatio,
                    payloadJson = c.payloadJson,
                    generatedAtMillis = c.generatedAt.epochMillis,
                    generatedAtZone = c.generatedAt.zoneId
                )
            },
            effectRecords = effects.map { e ->
                EffectRecordDto(
                    id = e.id.value,
                    medicationInstanceId = e.medicationInstanceId?.value,
                    doseRecordId = e.doseRecordId?.value,
                    observedAtMillis = e.observedAt.epochMillis,
                    observedAtZone = e.observedAt.zoneId,
                    durationMinutes = e.durationMinutes,
                    category = e.category.name,
                    description = e.description,
                    severity = e.severity
                )
            },
            healthRecords = healths.map { h ->
                HealthRecordDto(
                    id = h.id.value,
                    recordType = h.recordType.name,
                    name = h.name,
                    value = h.value,
                    unit = h.unit,
                    measuredAtMillis = h.measuredAt.epochMillis,
                    measuredAtZone = h.measuredAt.zoneId,
                    notes = h.notes
                )
            },
            reports = reportDtos
        )

        return json.encodeToString(PersonalDataBundle.serializer(), bundle)
    }

    suspend fun importJson(jsonContent: String): PersonalImportReport {
        val bundle = runCatching {
            json.decodeFromString(PersonalDataBundle.serializer(), jsonContent)
        }.getOrElse { err ->
            return PersonalImportReport(errors = listOf("Invalid personal data JSON: ${err.message}"))
        }

        val errors = mutableListOf<String>()
        var medsAdded = 0
        var plansAdded = 0
        var dosesAdded = 0
        var pkProfilesAdded = 0
        var obsAdded = 0
        var curvesAdded = 0
        var effectsAdded = 0
        var healthAdded = 0
        var reportsAdded = 0
        var skipped = 0

        val existingMedIds = medicationRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.medications) {
            if (existingMedIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                val strength = if (dto.strengthValue != null && dto.strengthUnit != null) {
                    Quantity(DecimalAmount(dto.strengthValue), dto.strengthUnit)
                } else {
                    null
                }
                medicationRepository.insert(
                    MedicationInstance(
                        id = EntityId(dto.id),
                        catalogDrugId = dto.catalogDrugId?.let(::EntityId),
                        displayName = dto.displayName,
                        ingredientSnapshot = dto.ingredientSnapshot,
                        strengthSnapshot = strength,
                        dosageForm = dto.dosageForm,
                        createdAt = RecordedTime(dto.createdAtMillis, dto.createdAtZone),
                        status = enumOrDefault(dto.status, MedicationStatus.ACTIVE)
                    )
                )
                existingMedIds += dto.id
                medsAdded++
            }.onFailure { errors += "Medication ${dto.id}: ${it.message}" }
        }

        val existingPlans = medicationPlanRepository.getAll()
        val existingPlanFingerprints = existingPlans.map { p ->
            "${p.medicationInstanceId.value}|${p.startAt.epochMillis}|${p.currentRevision?.scheduleSummary}"
        }.toMutableSet()
        for (dto in bundle.plans) {
            val firstRev = dto.revisions.minByOrNull { it.revisionNumber } ?: continue
            val lastRev = dto.revisions.maxByOrNull { it.revisionNumber } ?: firstRev
            val fp = "${dto.medicationInstanceId}|${dto.startAtMillis}|${lastRev.scheduleSummary}"
            if (existingPlans.any { it.id.value == dto.id } || existingPlanFingerprints.contains(fp)) {
                skipped++
                continue
            }
            runCatching {
                val created = medicationPlanRepository.createPlan(
                    medicationInstanceId = EntityId(dto.medicationInstanceId),
                    plannedDose = Quantity(DecimalAmount(firstRev.plannedDoseValue), firstRev.plannedDoseUnit),
                    route = enumOrDefault(firstRev.route, AdministrationRoute.ORAL),
                    scheduleSummary = firstRev.scheduleSummary,
                    schedule = firstRev.schedule?.toDomain(),
                    notes = firstRev.notes,
                    startAt = RecordedTime(dto.startAtMillis, dto.startAtZone),
                    endAt = if (dto.endAtMillis != null && dto.endAtZone != null) {
                        RecordedTime(dto.endAtMillis, dto.endAtZone)
                    } else {
                        null
                    }
                )
                dto.revisions.sortedBy { it.revisionNumber }.drop(1).forEach { rev ->
                    medicationPlanRepository.revisePlan(
                        planId = created.id,
                        status = enumOrDefault(dto.status, PlanStatus.ACTIVE),
                        plannedDose = Quantity(DecimalAmount(rev.plannedDoseValue), rev.plannedDoseUnit),
                        route = enumOrDefault(rev.route, AdministrationRoute.ORAL),
                        scheduleSummary = rev.scheduleSummary,
                        schedule = rev.schedule?.toDomain(),
                        notes = rev.notes
                    )
                }
                existingPlanFingerprints += fp
                plansAdded++
            }.onFailure { errors += "Plan ${dto.id}: ${it.message}" }
        }

        val existingDoseIds = doseRecordRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.doseRecords) {
            if (existingDoseIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                doseRecordRepository.insert(
                    DoseRecord(
                        id = EntityId(dto.id),
                        medicationInstanceId = EntityId(dto.medicationInstanceId),
                        planId = dto.planId?.let(::EntityId),
                        actualDose = Quantity(DecimalAmount(dto.actualDoseValue), dto.doseUnit),
                        route = enumOrDefault(dto.route, AdministrationRoute.ORAL),
                        takenAt = RecordedTime(dto.takenAtMillis, dto.takenAtZone),
                        recordedAt = RecordedTime(dto.recordedAtMillis, dto.recordedAtZone),
                        status = enumOrDefault(dto.status, DoseRecordStatus.TAKEN),
                        notes = dto.notes
                    )
                )
                existingDoseIds += dto.id
                dosesAdded++
            }.onFailure { errors += "DoseRecord ${dto.id}: ${it.message}" }
        }

        for (dto in bundle.userPkProfiles) {
            val existingUserProfiles = pkProfileRepository.getUserProfiles(EntityId(dto.medicationInstanceId))
            if (existingUserProfiles.any { it.id.value == dto.id }) {
                skipped++
                continue
            }
            runCatching {
                val iiv = if (dto.clCvPercent != null || dto.v1CvPercent != null) {
                    PkIivParams(clCvPercent = dto.clCvPercent, v1CvPercent = dto.v1CvPercent)
                } else {
                    null
                }
                pkProfileRepository.upsertUserProfile(
                    PkParameterProfile(
                        id = EntityId(dto.id),
                        source = PkParameterSource.USER_CUSTOM,
                        medicationInstanceId = EntityId(dto.medicationInstanceId),
                        route = enumOrDefault(dto.route, AdministrationRoute.ORAL),
                        formulation = dto.formulation,
                        compartment = PkCompartmentParams(
                            v1Liters = dto.v1Liters,
                            clLitersPerHour = dto.clLitersPerHour,
                            v2Liters = dto.v2Liters,
                            q2LitersPerHour = dto.q2LitersPerHour,
                            v3Liters = dto.v3Liters,
                            q3LitersPerHour = dto.q3LitersPerHour,
                            isApparentOverF = dto.isApparentOverF
                        ),
                        absorption = PkAbsorptionParams(
                            model = enumOrDefault(dto.absorptionModel, PkAbsorptionModel.FIRST_ORDER),
                            kaPerHour = dto.kaPerHour,
                            bioavailabilityF = dto.bioavailabilityF,
                            lagTimeHours = dto.lagTimeHours,
                            infusionDurationHours = dto.infusionDurationHours,
                            transitCount = dto.transitCount,
                            transitRatePerHour = dto.transitRatePerHour
                        ),
                        nca = PkNcaParams(
                            halfLifeHours = dto.halfLifeHours,
                            tmaxHours = dto.tmaxHours,
                            referenceDoseMg = dto.referenceDoseMg,
                            referenceCmax = dto.referenceCmax,
                            referenceAucInf = dto.referenceAucInf,
                            concentrationUnit = dto.concentrationUnit
                        ),
                        iiv = iiv,
                        referenceWeightKg = dto.referenceWeightKg,
                        notes = dto.notes,
                        updatedAt = RecordedTime(dto.updatedAtMillis, dto.updatedAtZone)
                    )
                )
                pkProfilesAdded++
            }.onFailure { errors += "UserPkProfile ${dto.id}: ${it.message}" }
        }

        val existingObsIds = pkObservationRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.pkObservations) {
            if (existingObsIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                pkObservationRepository.insert(
                    PkObservation(
                        id = EntityId(dto.id),
                        medicationInstanceId = EntityId(dto.medicationInstanceId),
                        doseRecordId = dto.doseRecordId?.let(::EntityId),
                        concentration = Quantity(DecimalAmount(dto.concentrationValue), dto.concentrationUnit),
                        sampledAt = RecordedTime(dto.sampledAtMillis, dto.sampledAtZone),
                        notes = dto.notes
                    )
                )
                existingObsIds += dto.id
                obsAdded++
            }.onFailure { errors += "PkObservation ${dto.id}: ${it.message}" }
        }

        val existingCurveIds = pkCurveRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.pkCurves) {
            if (existingCurveIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                pkCurveRepository.insert(
                    PkCurveSnapshot(
                        id = EntityId(dto.id),
                        medicationInstanceId = EntityId(dto.medicationInstanceId),
                        tier = enumOrDefault(dto.tier, PkConfidenceTier.HALF_LIFE_APPROX),
                        confidenceBadge = dto.confidenceBadge,
                        concentrationUnit = dto.concentrationUnit,
                        cmax = dto.cmax,
                        tmaxHours = dto.tmaxHours,
                        ctrough = dto.ctrough,
                        aucWindow = dto.aucWindow,
                        cssAvg = dto.cssAvg,
                        accumulationRatio = dto.accumulationRatio,
                        payloadJson = dto.payloadJson,
                        generatedAt = RecordedTime(dto.generatedAtMillis, dto.generatedAtZone)
                    )
                )
                existingCurveIds += dto.id
                curvesAdded++
            }.onFailure { errors += "PkCurve ${dto.id}: ${it.message}" }
        }

        val existingEffectIds = effectRecordRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.effectRecords) {
            if (existingEffectIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                effectRecordRepository.insert(
                    EffectRecord(
                        id = EntityId(dto.id),
                        medicationInstanceId = dto.medicationInstanceId?.let(::EntityId),
                        doseRecordId = dto.doseRecordId?.let(::EntityId),
                        observedAt = RecordedTime(dto.observedAtMillis, dto.observedAtZone),
                        durationMinutes = dto.durationMinutes,
                        category = enumOrDefault(dto.category, ObservedEffectCategory.OTHER),
                        description = dto.description,
                        severity = dto.severity
                    )
                )
                existingEffectIds += dto.id
                effectsAdded++
            }.onFailure { errors += "EffectRecord ${dto.id}: ${it.message}" }
        }

        val existingHealthIds = healthRecordRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.healthRecords) {
            if (existingHealthIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                healthRecordRepository.insert(
                    HealthRecord(
                        id = EntityId(dto.id),
                        recordType = enumOrDefault(dto.recordType, HealthRecordType.OTHER),
                        name = dto.name,
                        value = dto.value,
                        unit = dto.unit,
                        measuredAt = RecordedTime(dto.measuredAtMillis, dto.measuredAtZone),
                        notes = dto.notes
                    )
                )
                existingHealthIds += dto.id
                healthAdded++
            }.onFailure { errors += "HealthRecord ${dto.id}: ${it.message}" }
        }

        val existingReportIds = reportRepository.getAll().map { it.id.value }.toMutableSet()
        for (dto in bundle.reports) {
            if (existingReportIds.contains(dto.id)) {
                skipped++
                continue
            }
            runCatching {
                val report = Report(
                    id = EntityId(dto.id),
                    title = dto.title,
                    visibility = enumOrDefault(dto.visibility, ReportVisibility.PRIVATE),
                    createdAt = RecordedTime(dto.createdAtMillis, dto.createdAtZone),
                    updatedAt = RecordedTime(dto.updatedAtMillis, dto.updatedAtZone)
                )
                val sortedRevs = dto.revisions.sortedBy { it.revisionNumber }
                if (sortedRevs.isEmpty()) {
                    reportRepository.saveDraft(report, "", null)
                } else {
                    sortedRevs.forEach { rev ->
                        reportRepository.saveDraft(report, rev.markdownContent, rev.snapshotManifest)
                    }
                }
                existingReportIds += dto.id
                reportsAdded++
            }.onFailure { errors += "Report ${dto.id}: ${it.message}" }
        }

        return PersonalImportReport(
            medicationsImported = medsAdded,
            plansImported = plansAdded,
            doseRecordsImported = dosesAdded,
            pkProfilesImported = pkProfilesAdded,
            pkObservationsImported = obsAdded,
            pkCurvesImported = curvesAdded,
            effectRecordsImported = effectsAdded,
            healthRecordsImported = healthAdded,
            reportsImported = reportsAdded,
            skippedDuplicates = skipped,
            errors = errors
        )
    }

    private fun PlanScheduleDto.toDomain(): PlanSchedule {
        val parsedType = enumOrDefault(type, PlanScheduleType.DAILY_TIMES)
        val parsedTimes = dailyTimes.mapNotNull(DailyClockTime::parse).distinct().sorted()
        return PlanSchedule(
            type = parsedType,
            dailyTimes = if (parsedType == PlanScheduleType.DAILY_TIMES && parsedTimes.isEmpty()) {
                listOf(DailyClockTime(8, 0))
            } else {
                parsedTimes
            },
            intervalDays = intervalDays.coerceAtLeast(1),
            intervalHours = intervalHours?.takeIf { it.isFinite() && it > 0.0 },
            reminderEnabled = reminderEnabled,
            leadMinutes = leadMinutes.coerceIn(0, 120)
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String, fallback: T): T {
        val normalized = raw.trim().uppercase()
        return enumValues<T>().firstOrNull { it.name == normalized } ?: fallback
    }
}
