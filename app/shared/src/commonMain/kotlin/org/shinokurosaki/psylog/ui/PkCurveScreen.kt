package org.shinokurosaki.psylog.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.localPartsToRecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.EffectRecord
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationPlan
import org.shinokurosaki.psylog.core.domain.model.PkCurveSnapshot
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.PlanStatus
import org.shinokurosaki.psylog.engine.pk.DdiActiveDrugInput
import org.shinokurosaki.psylog.engine.pk.DdiEngine
import org.shinokurosaki.psylog.engine.pk.DdiEvaluationResult
import org.shinokurosaki.psylog.engine.pk.DdiSeverity
import org.shinokurosaki.psylog.engine.pk.MapBayesianCalibrator
import org.shinokurosaki.psylog.engine.pk.PkCalibrationRequest
import org.shinokurosaki.psylog.engine.pk.PkCalibrationResult
import org.shinokurosaki.psylog.engine.pk.PkCurvePoint
import org.shinokurosaki.psylog.engine.pk.PkDoseEvent
import org.shinokurosaki.psylog.engine.pk.PkEngine
import org.shinokurosaki.psylog.engine.pk.PkObservationPoint
import org.shinokurosaki.psylog.engine.pk.PkPatientCovariates
import org.shinokurosaki.psylog.engine.pk.PkSimulationRequest
import org.shinokurosaki.psylog.engine.pk.PkSimulationResult
import org.shinokurosaki.psylog.engine.pk.PkUnitConverter
import org.shinokurosaki.psylog.engine.pk.PlanScheduleEngine
import org.shinokurosaki.psylog.engine.pk.ScheduledDoseOccurrence
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietDeleteButton
import org.shinokurosaki.psylog.ui.theme.QuietHeroPlate
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPlate
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton
import org.shinokurosaki.psylog.ui.theme.segmentedRowShape
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private enum class CurveWindowPreset(val label: String, val hours: Double) {
    H24("24h", 24.0),
    H48("48h", 48.0),
    H72("72h", 72.0),
    D7("7d", 168.0),
}

private data class CurveAxisTick(
    val timeHours: Double,
    val fraction: Float,
    val primaryLabel: String,
    val secondaryLabel: String?,
)

private data class CurveEventMarker(
    val id: String,
    val timeHours: Double,
    val isEffect: Boolean,
    val isPlanned: Boolean = false,
    val label: String,
)

private data class ActiveDrugCurveSeries(
    val medication: MedicationInstance,
    val profile: PkParameterProfile,
    val route: AdministrationRoute,
    val color: Color,
    val doseEvents: List<PkDoseEvent>,
    val result: PkSimulationResult,
    val baselineResult: PkSimulationResult? = null,
    val baselineLabel: String? = null,
    val ddiClMultiplier: Double? = null,
    val projectedFutureDoseCount: Int = 0,
    val currentConcentration: Double,
    val peakInWindow: Double,
)

@Composable
fun PkCurveScreen(
    medications: List<MedicationInstance>,
    catalogDrugs: List<CatalogDrug>,
    plans: List<MedicationPlan>,
    doseRecords: List<DoseRecord>,
    pkObservations: List<PkObservation>,
    effectRecords: List<EffectRecord>,
    savedBodyWeightKg: Double?,
    enabled: Boolean,
    bottomPadding: PaddingValues,
    onResolveProfile: suspend (MedicationInstance, AdministrationRoute) -> PkParameterProfile?,
    onSaveUserProfile: suspend (PkParameterProfile) -> Unit,
    onSaveBodyWeight: suspend (Double) -> Unit,
    onAddObservation: suspend (MedicationInstance, String, String, RecordedTime, String) -> Unit,
    onDeleteObservation: suspend (EntityId) -> Unit,
    onSaveCurveSnapshot: suspend (PkCurveSnapshot) -> Unit,
    onNavigateToLibrary: () -> Unit,
    onNavigateToRecords: () -> Unit,
) {
    val c = QLColors
    val seriesColors = remember(c.isDark) {
        if (c.isDark) {
            listOf(
                c.inkBlue,
                c.rose,
                Color(0xFF9AC8CE),
                Color(0xFFD4BFA8),
                Color(0xFFA8C9B5),
                Color(0xFFBEBBE8),
            )
        } else {
            listOf(
                c.inkBlue,
                c.rose,
                Color(0xFF4A7278),
                Color(0xFF7D6A58),
                Color(0xFF567262),
                Color(0xFF5E5B8C),
            )
        }
    }

    var windowPreset by remember { mutableStateOf(CurveWindowPreset.H48) }
    var bodyWeightText by remember(savedBodyWeightKg) {
        mutableStateOf(savedBodyWeightKg?.let(::fmtNum) ?: "70")
    }
    var focusedMedId by remember { mutableStateOf<EntityId?>(null) }
    var activeSeries by remember { mutableStateOf<List<ActiveDrugCurveSeries>>(emptyList()) }
    var ddiEvaluation by remember {
        mutableStateOf(DdiEvaluationResult(emptyList(), emptyMap(), emptyMap()))
    }
    var enableDdiPkModulation by remember { mutableStateOf(false) }
    val hasSchedulableActivePlans = remember(plans) {
        plans.any { it.status == PlanStatus.ACTIVE && PlanScheduleEngine.resolveEffectiveSchedule(it.currentRevision) != null }
    }
    var projectFuturePlans by remember { mutableStateOf(false) }
    var projectedOccurrences by remember { mutableStateOf<List<ScheduledDoseOccurrence>>(emptyList()) }
    var nowAnchor by remember { mutableStateOf(RecordedTime.now()) }
    var probedTimeHours by remember { mutableStateOf<Double?>(null) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    // Focused-drug calibration & lab entry state
    var calibratedResult by remember { mutableStateOf<PkCalibrationResult?>(null) }
    var calibratedSim by remember { mutableStateOf<PkSimulationResult?>(null) }
    var showLabInput by remember { mutableStateOf(false) }
    var obsSampledAt by remember { mutableStateOf<RecordedTime?>(RecordedTime.now()) }
    var obsPickerResetNonce by remember { mutableIntStateOf(0) }
    var obsValue by remember { mutableStateOf("") }
    var obsUnit by remember { mutableStateOf("ng/mL") }
    var obsNotes by remember { mutableStateOf("") }
    var calNotice by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    // Automatically evaluate ALL medications that have doses (or projected future plan doses) + PK profiles on a shared timeline centered on t=0 (now).
    LaunchedEffect(
        medications,
        catalogDrugs,
        plans,
        doseRecords,
        windowPreset,
        bodyWeightText,
        enableDdiPkModulation,
        projectFuturePlans,
        refreshNonce,
        seriesColors,
    ) {
        val now = RecordedTime.now()
        val nowMillis = now.epochMillis
        nowAnchor = now
        val weight = bodyWeightText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: savedBodyWeightKg ?: 70.0
        val startH = -windowPreset.hours * 0.25
        val endH = windowPreset.hours * 0.75
        val endMillis = nowMillis + (endH * 3_600_000.0).toLong()
        val lookbackMillis = nowMillis - 30L * 24L * 3_600_000L

        val catalogById = catalogDrugs.associateBy { it.id }
        fun resolveCatalogDrug(med: MedicationInstance): CatalogDrug? {
            med.catalogDrugId?.let { catalogById[it] }?.let { return it }
            val ing = med.ingredientSnapshot?.trim()?.lowercase()
            if (!ing.isNullOrEmpty()) {
                catalogDrugs.firstOrNull { it.genericName.trim().lowercase() == ing }?.let { return it }
            }
            val name = med.displayName.trim().lowercase()
            return catalogDrugs.firstOrNull {
                it.displayName.trim().lowercase() == name || it.genericName.trim().lowercase() == name
            }
        }

        val allFutureOccs = if (projectFuturePlans) {
            plans.flatMap { plan ->
                PlanScheduleEngine.expandPlanOccurrences(
                    plan = plan,
                    fromMillis = nowMillis + 60_000L,
                    toMillis = endMillis,
                    zoneId = now.zoneId,
                    recentTakenDoses = doseRecords,
                    deduplicateTaken = true,
                )
            }
        } else {
            emptyList()
        }
        projectedOccurrences = allFutureOccs
        val futureByMed = allFutureOccs.groupBy { it.medicationInstanceId }

        val baselineBuilt = mutableListOf<ActiveDrugCurveSeries>()
        var colorIdx = 0

        for (med in medications) {
            val medDoses = doseRecords
                .filter {
                    it.medicationInstanceId == med.id &&
                        it.status == DoseRecordStatus.TAKEN &&
                        it.takenAt.epochMillis >= lookbackMillis
                }
                .sortedBy { it.takenAt.epochMillis }
            val medFutureOccs = futureByMed[med.id].orEmpty()
            if (medDoses.isEmpty() && medFutureOccs.isEmpty()) continue

            val preferredRoute = medDoses.lastOrNull()?.route
                ?: medFutureOccs.firstOrNull()?.route
                ?: AdministrationRoute.ORAL
            val profile = onResolveProfile(med, preferredRoute)
                ?: AdministrationRoute.entries.firstNotNullOfOrNull { r ->
                    if (r == preferredRoute) null else onResolveProfile(med, r)
                }
                ?: continue

            val actualEvents = medDoses.mapNotNull { rec ->
                val raw = rec.actualDose.value.raw.toDoubleOrNull() ?: return@mapNotNull null
                val mg = PkUnitConverter.doseToMg(raw, rec.actualDose.unit) ?: return@mapNotNull null
                val tH = (rec.takenAt.epochMillis - nowMillis) / 3_600_000.0
                PkDoseEvent(timeHours = tH, doseMg = mg, route = rec.route)
            }
            val plannedEvents = medFutureOccs.mapNotNull { occ ->
                val raw = occ.plannedDose.value.raw.toDoubleOrNull() ?: return@mapNotNull null
                val mg = PkUnitConverter.doseToMg(raw, occ.plannedDose.unit) ?: return@mapNotNull null
                val tH = (occ.scheduledAt.epochMillis - nowMillis) / 3_600_000.0
                PkDoseEvent(timeHours = tH, doseMg = mg, route = occ.route)
            }
            val combinedEvents = (actualEvents + plannedEvents).sortedBy { it.timeHours }
            if (combinedEvents.isEmpty()) continue

            val sim = PkEngine.simulate(
                PkSimulationRequest(
                    profile = profile,
                    doses = combinedEvents,
                    covariates = PkPatientCovariates(bodyWeightKg = weight),
                    startHours = startH,
                    endHours = endH,
                    sampleCount = 160,
                    monteCarloSamples = 60,
                )
            )
            if (sim.points.isEmpty()) continue

            val washoutBaseline = if (plannedEvents.isNotEmpty() && actualEvents.isNotEmpty()) {
                PkEngine.simulate(
                    PkSimulationRequest(
                        profile = profile,
                        doses = actualEvents,
                        covariates = PkPatientCovariates(bodyWeightKg = weight),
                        startHours = startH,
                        endHours = endH,
                        sampleCount = 160,
                        monteCarloSamples = 0,
                    )
                ).takeIf { it.points.isNotEmpty() }
            } else {
                null
            }

            val currentConc = interpolateAtTime(sim.points, 0.0)
            val peakWin = sim.points.maxOfOrNull { it.median } ?: 0.0
            // Include any drug that currently has active concentration (>0) or meaningful activity in the visible window.
            val activeThreshold = if (sim.isRelativeMode) 0.5 else 1e-3
            if (currentConc > activeThreshold || peakWin > activeThreshold) {
                baselineBuilt += ActiveDrugCurveSeries(
                    medication = med,
                    profile = profile,
                    route = profile.route,
                    color = seriesColors[colorIdx % seriesColors.size],
                    doseEvents = combinedEvents,
                    result = sim,
                    baselineResult = washoutBaseline,
                    baselineLabel = if (washoutBaseline != null) "虚线为仅已服基线" else null,
                    projectedFutureDoseCount = plannedEvents.size,
                    currentConcentration = currentConc,
                    peakInWindow = peakWin,
                )
                colorIdx++
            }
        }

        // Evaluate Layer A + Layer B DDI across all currently active drugs
        val ddiInputs = baselineBuilt.map { series ->
            val ddiProfile = resolveCatalogDrug(series.medication)?.ddiProfile
            val concMgL = if (series.result.isRelativeMode) {
                null
            } else {
                PkUnitConverter.toMgPerLiter(series.currentConcentration, series.result.concentrationUnit)
            }
            DdiActiveDrugInput(
                medicationId = series.medication.id,
                displayName = series.medication.displayName,
                ddiProfile = ddiProfile,
                currentConcentrationMgPerLiter = concMgL,
                isActive = true,
            )
        }
        val ddiRes = DdiEngine.evaluate(ddiInputs)
        ddiEvaluation = ddiRes

        // Layer B (optional, default OFF): re-simulate affected victim drugs with DDI clearance multiplier
        val finalBuilt = if (enableDdiPkModulation && ddiRes.hasPkModulation) {
            baselineBuilt.map { series ->
                val mult = ddiRes.victimClMultipliers[series.medication.id]
                if (mult == null) {
                    series
                } else {
                    val ddiSim = PkEngine.simulate(
                        PkSimulationRequest(
                            profile = series.profile,
                            doses = series.doseEvents,
                            covariates = PkPatientCovariates(bodyWeightKg = weight),
                            startHours = startH,
                            endHours = endH,
                            sampleCount = 160,
                            monteCarloSamples = 60,
                            ddiClMultiplier = mult,
                            isDdiAdjusted = true,
                        )
                    )
                    if (ddiSim.points.isEmpty()) {
                        series
                    } else {
                        series.copy(
                            result = ddiSim,
                            baselineResult = series.result,
                            baselineLabel = "虚线为无合用基线",
                            ddiClMultiplier = mult,
                            currentConcentration = interpolateAtTime(ddiSim.points, 0.0),
                            peakInWindow = ddiSim.points.maxOfOrNull { it.median } ?: 0.0,
                        )
                    }
                }
            }
        } else {
            baselineBuilt
        }

        val sorted = finalBuilt.sortedByDescending { it.currentConcentration }
        activeSeries = sorted
        if (focusedMedId != null && sorted.none { it.medication.id == focusedMedId }) {
            focusedMedId = null
            calibratedResult = null
            calibratedSim = null
        }
    }

    val focusedSeries = remember(activeSeries, focusedMedId) {
        activeSeries.firstOrNull { it.medication.id == focusedMedId }
    }
    val singleAutoSeries = remember(activeSeries, focusedSeries) {
        focusedSeries ?: if (activeSeries.size == 1) activeSeries.first() else null
    }
    val parsedWeight = bodyWeightText.trim().toDoubleOrNull()?.takeIf { it in 1.0..500.0 }
    val weightIsModified = parsedWeight != null &&
        (savedBodyWeightKg == null || abs(parsedWeight - savedBodyWeightKg) > 0.05)

    val axisTicks = remember(nowAnchor, windowPreset) {
        buildClockAxisTicks(
            nowAnchor = nowAnchor,
            startHours = -windowPreset.hours * 0.25,
            endHours = windowPreset.hours * 0.75,
            preset = windowPreset,
        )
    }
    val nowParts = remember(nowAnchor) { nowAnchor.toLocalParts() }
    val windowStartH = -windowPreset.hours * 0.25
    val windowEndH = windowPreset.hours * 0.75
    val activeReadoutTimeH = probedTimeHours?.coerceIn(windowStartH, windowEndH) ?: 0.0
    val isProbing = probedTimeHours != null
    val probedParts = remember(nowAnchor, activeReadoutTimeH, isProbing) {
        if (!isProbing) null
        else RecordedTime(
            epochMillis = nowAnchor.epochMillis + (activeReadoutTimeH * 3_600_000.0).toLong(),
            zoneId = nowAnchor.zoneId,
        ).toLocalParts()
    }

    val medNameMap = remember(medications) { medications.associate { it.id to it.displayName } }
    val inWindowEvents = remember(
        doseRecords, effectRecords, projectedOccurrences, activeSeries, singleAutoSeries, nowAnchor, windowStartH, windowEndH, medNameMap
    ) {
        val allowedIds = if (singleAutoSeries != null) {
            setOf(singleAutoSeries.medication.id)
        } else {
            activeSeries.map { it.medication.id }.toSet()
        }
        val markers = mutableListOf<CurveEventMarker>()
        doseRecords
            .filter { it.status == DoseRecordStatus.TAKEN && it.medicationInstanceId in allowedIds }
            .forEach { d ->
                val relH = (d.takenAt.epochMillis - nowAnchor.epochMillis) / 3_600_000.0
                if (relH in windowStartH..windowEndH) {
                    val tStr = d.takenAt.toLocalParts().formatTime()
                    val mName = if (singleAutoSeries != null) "" else "${medNameMap[d.medicationInstanceId].orEmpty()} "
                    markers += CurveEventMarker(
                        id = "dose-${d.id.value}",
                        timeHours = relH,
                        isEffect = false,
                        isPlanned = false,
                        label = "用药 $tStr · $mName${d.actualDose.value.raw}${d.actualDose.unit}",
                    )
                }
            }
        projectedOccurrences
            .filter { it.medicationInstanceId in allowedIds }
            .forEach { occ ->
                val relH = (occ.scheduledAt.epochMillis - nowAnchor.epochMillis) / 3_600_000.0
                if (relH in windowStartH..windowEndH) {
                    val tStr = occ.scheduledAt.toLocalParts().formatTime()
                    val mName = if (singleAutoSeries != null) "" else "${medNameMap[occ.medicationInstanceId].orEmpty()} "
                    markers += CurveEventMarker(
                        id = "plan-${occ.planId.value}-${occ.scheduledAt.epochMillis}",
                        timeHours = relH,
                        isEffect = false,
                        isPlanned = true,
                        label = "计划 $tStr · $mName${occ.plannedDose.value.raw}${occ.plannedDose.unit}",
                    )
                }
            }
        effectRecords
            .filter { it.medicationInstanceId == null || it.medicationInstanceId in allowedIds }
            .forEach { e ->
                val relH = (e.observedAt.epochMillis - nowAnchor.epochMillis) / 3_600_000.0
                if (relH in windowStartH..windowEndH) {
                    val tStr = e.observedAt.toLocalParts().formatTime()
                    val shortDesc = e.description.take(8)
                    markers += CurveEventMarker(
                        id = "eff-${e.id.value}",
                        timeHours = relH,
                        isEffect = true,
                        isPlanned = false,
                        label = "${e.category.zhLabel()} $tStr · $shortDesc",
                    )
                }
            }
        markers.sortedBy { it.timeHours }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (activeSeries.isEmpty()) {
            item {
                QuietHeroPlate {
                    Text("实时浓度", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("0", style = MaterialTheme.typography.displayLarge, color = c.ink)
                        Text(
                            text = "种活跃药物",
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.inkTertiary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasSchedulableActivePlans) {
                            QuietPrimaryButton(
                                text = "按计划预估未来曲线",
                                onClick = { projectFuturePlans = true },
                            )
                        } else {
                            QuietPrimaryButton(text = "去药库配参数", onClick = onNavigateToLibrary)
                        }
                        QuietTonalButton(text = "记一次用药", onClick = onNavigateToRecords)
                    }
                }
            }
            item {
                BodyWeightSettingRow(
                    bodyWeightText = bodyWeightText,
                    savedBodyWeightKg = savedBodyWeightKg,
                    parsedWeight = parsedWeight,
                    weightIsModified = weightIsModified,
                    enabled = enabled,
                    onValueChange = { bodyWeightText = it },
                    onSave = { validWeight ->
                        scope.launch {
                            onSaveBodyWeight(validWeight)
                            refreshNonce++
                        }
                    },
                )
            }
            item { Spacer(Modifier.height(12.dp)) }
            return@LazyColumn
        }

        // Hero Plate: Current Blood Concentration + Overlaid Quiet Chart
        item {
            QuietHeroPlate {
                val activeFocus = singleAutoSeries
                val displayedFocusSim = if (focusedSeries != null && calibratedSim != null) calibratedSim else activeFocus?.result
                val displayedFocusConc = displayedFocusSim?.let { interpolateAtTime(it.points, activeReadoutTimeH) }

                // Eyebrow + badge/back pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val timeLabel = if (isProbing && probedParts != null) {
                        "查看 ${probedParts.formatShortDateTime()}"
                    } else {
                        "当前浓度"
                    }
                    Text(
                        text = if (activeFocus != null) {
                            "${activeFocus.medication.displayName} · $timeLabel"
                        } else if (isProbing && probedParts != null) {
                            "查看时刻 · ${probedParts.formatShortDateTime()}"
                        } else {
                            "当前有浓度 · 归一化叠加"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isProbing) c.inkBlue else c.inkSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isProbing) {
                            QuietPill(
                                text = "回到现在",
                                rose = true,
                                onClick = { probedTimeHours = null },
                            )
                        }
                        if (focusedSeries != null && activeSeries.size > 1) {
                            QuietPill(
                                text = "叠加全部 (${activeSeries.size})",
                                highlighted = true,
                                onClick = {
                                    focusedMedId = null
                                    calibratedResult = null
                                    calibratedSim = null
                                    calNotice = null
                                },
                            )
                        } else if (displayedFocusSim != null) {
                            QuietPill(
                                text = displayedFocusSim.confidenceBadge,
                                highlighted = !displayedFocusSim.isRelativeMode && activeFocus?.ddiClMultiplier == null,
                                rose = displayedFocusSim.isRelativeMode || activeFocus?.ddiClMultiplier != null,
                            )
                        } else {
                            QuietPill(
                                text = if (enableDdiPkModulation && ddiEvaluation.hasPkModulation) "DDI 模拟中" else "同步时间轴",
                                highlighted = !(enableDdiPkModulation && ddiEvaluation.hasPkModulation),
                                rose = enableDdiPkModulation && ddiEvaluation.hasPkModulation,
                            )
                        }
                    }
                }

                // Hero Metric (46sp tabular)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (activeFocus != null && displayedFocusSim != null && displayedFocusConc != null) {
                        Text(
                            text = fmtNum(displayedFocusConc),
                            style = MaterialTheme.typography.displayLarge,
                            color = c.ink,
                        )
                        Text(
                            text = displayedFocusSim.concentrationUnit,
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.inkTertiary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    } else {
                        Text(
                            text = activeSeries.size.toString(),
                            style = MaterialTheme.typography.displayLarge,
                            color = c.ink,
                        )
                        Text(
                            text = "种药物活跃中",
                            style = MaterialTheme.typography.bodyLarge,
                            color = c.inkTertiary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }

                // Quiet Overlaid Chart
                val obsPlotForFocused = remember(activeFocus, pkObservations, nowAnchor, displayedFocusSim) {
                    if (activeFocus == null || displayedFocusSim == null || displayedFocusSim.isRelativeMode) {
                        emptyList()
                    } else {
                        pkObservations
                            .filter { it.medicationInstanceId == activeFocus.medication.id }
                            .mapNotNull { obs ->
                                val raw = obs.concentration.value.raw.toDoubleOrNull() ?: return@mapNotNull null
                                val mgL = PkUnitConverter.toMgPerLiter(raw, obs.concentration.unit)
                                    ?: return@mapNotNull null
                                val disp = PkUnitConverter.fromMgPerLiter(mgL, displayedFocusSim.concentrationUnit)
                                ((obs.sampledAt.epochMillis - nowAnchor.epochMillis) / 3_600_000.0) to disp
                            }
                    }
                }

                // Chart top scale / "Now" timestamp bar
                val yTopLabel = remember(activeFocus, displayedFocusSim, obsPlotForFocused) {
                    if (activeFocus != null && displayedFocusSim != null) {
                        val maxMain = displayedFocusSim.points.maxOfOrNull { max(it.p95 ?: it.median, it.metaboliteMedian ?: 0.0) } ?: 0.0
                        val maxBaseline = activeFocus.baselineResult?.points?.maxOfOrNull { it.median } ?: 0.0
                        val maxObs = obsPlotForFocused.maxOfOrNull { it.second } ?: 0.0
                        val ceil = max(max(maxMain, maxBaseline), maxObs).coerceAtLeast(1e-6) * 1.08
                        val suffix = if (activeFocus.baselineResult != null && calibratedSim == null) {
                            " · ${activeFocus.baselineLabel ?: "虚线为基线"}"
                        } else ""
                        "纵轴上限 ${fmtNum(ceil)} ${displayedFocusSim.concentrationUnit}$suffix"
                    } else {
                        "纵轴：各药峰值归一化 0–100%"
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = yTopLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkTertiary,
                    )
                    Text(
                        text = if (isProbing && probedParts != null) {
                            val rel = if (activeReadoutTimeH >= 0) "+${fmtNum(activeReadoutTimeH)}h" else "${fmtNum(activeReadoutTimeH)}h"
                            "${probedParts.formatShortDateTime()} ($rel)"
                        } else {
                            "点击或拖动曲线读数"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isProbing) c.inkBlue else c.inkTertiary,
                    )
                }

                QuietMultiDrugChart(
                    allSeries = activeSeries,
                    focusedSeries = activeFocus,
                    calibratedSim = if (focusedSeries != null) calibratedSim else null,
                    obsPoints = obsPlotForFocused,
                    axisTicks = axisTicks,
                    eventMarkers = inWindowEvents,
                    probedTimeHours = probedTimeHours,
                    onProbeTimeChange = { probedTimeHours = it },
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                )

                // Exact-positioned clock time axis labels below tick marks
                QuietTimeAxisLabels(
                    ticks = axisTicks,
                    nowFraction = (0.0 - windowStartH) / windowPreset.hours,
                    nowTimeText = nowParts.formatTime(),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Co-axial dose & effect event pills (tap to snap crosshair to exact event moment)
                if (inWindowEvents.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        inWindowEvents.forEach { ev ->
                            val selectedEv = probedTimeHours != null && abs(probedTimeHours!! - ev.timeHours) < 0.05
                            QuietPill(
                                text = ev.label,
                                highlighted = !ev.isEffect && selectedEv,
                                rose = ev.isEffect,
                                onClick = {
                                    probedTimeHours = if (selectedEv) null else ev.timeHours
                                },
                            )
                        }
                    }
                }

                // Compact time window connected group + optional plan future projection pill
                if (hasSchedulableActivePlans) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QuietPill(
                            text = if (projectFuturePlans) "按计划预估未来：开" else "按计划预估未来：关",
                            highlighted = projectFuturePlans,
                            onClick = {
                                projectFuturePlans = !projectFuturePlans
                                calibratedResult = null
                                calibratedSim = null
                            },
                        )
                        if (projectFuturePlans && projectedOccurrences.isNotEmpty()) {
                            QuietPill(text = "窗口内计划给药 ${projectedOccurrences.size} 次", rose = true)
                        }
                    }
                }
                QuietConnectedButtonGroup(
                    options = CurveWindowPreset.entries,
                    selected = windowPreset,
                    labelOf = { it.label },
                    onSelect = {
                        windowPreset = it
                        probedTimeHours = null
                        calibratedResult = null
                        calibratedSim = null
                    },
                    inPlate = true,
                )
            }
        }

        // Real-time / Probed Blood Concentration List for ALL active drugs
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                activeSeries.forEachIndexed { idx, series ->
                    val isSelected = focusedMedId == series.medication.id
                    val targetSimForRow = if (isSelected && calibratedSim != null) calibratedSim!! else series.result
                    val displayConc = interpolateAtTime(targetSimForRow.points, activeReadoutTimeH)
                    val displayUnit = targetSimForRow.concentrationUnit
                    val displayBadge = targetSimForRow.confidenceBadge
                    val shape = segmentedRowShape(idx, activeSeries.size)

                    Surface(
                        shape = shape,
                        color = if (isSelected) c.plateSubtle else c.plate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .clickable {
                                if (focusedMedId == series.medication.id) {
                                    focusedMedId = null
                                } else {
                                    focusedMedId = series.medication.id
                                    obsUnit = series.result.concentrationUnit.takeIf { it != "% peak" } ?: "ng/mL"
                                }
                                calibratedResult = null
                                calibratedSim = null
                                calNotice = null
                                showLabInput = false
                            },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(series.color),
                                )
                                Column {
                                    Text(
                                        text = series.medication.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = c.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val subParts = listOfNotNull(
                                        series.profile.formulation?.takeIf { !series.medication.displayName.contains(it) },
                                        series.projectedFutureDoseCount.takeIf { it > 0 }?.let { "含未来计划 $it 次" },
                                        series.ddiClMultiplier?.let { "DDI CL ×${fmtNum(it)}" },
                                        "峰值 ${fmtNum(series.peakInWindow)} $displayUnit",
                                        displayBadge,
                                    ).joinToString(" · ")
                                    Text(
                                        text = subParts,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "${fmtNum(displayConc)} $displayUnit",
                                style = MaterialTheme.typography.labelLarge,
                                color = series.color,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Layer A + Layer B: Quiet DDI Reference & Optional PK Clearance Modulation
        if (ddiEvaluation.findings.isNotEmpty()) {
            item {
                val hasHigh = ddiEvaluation.findings.any { it.severity == DdiSeverity.HIGH }
                val ddiSubtitle = if (enableDdiPkModulation && ddiEvaluation.hasPkModulation) {
                    "已开启合用 CL 估算叠加 · 虚线对比基线"
                } else {
                    "合用酶学与药效参考 · 点击展开"
                }
                QuietSegmentedRow(
                    index = 0,
                    count = 1,
                    title = "合用相互作用参考（DDI）",
                    subtitle = ddiSubtitle,
                    value = "${ddiEvaluation.findings.size} 项提示",
                    valueColor = if (hasHigh || enableDdiPkModulation) c.rose else c.inkBlue,
                    expandedContent = {
                        if (ddiEvaluation.hasPkModulation) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QuietPill(
                                    text = if (enableDdiPkModulation) {
                                        "模拟合用酶抑/酶诱影响（估算）：开"
                                    } else {
                                        "模拟合用酶抑/酶诱影响（估算）：关"
                                    },
                                    rose = enableDdiPkModulation,
                                    onClick = {
                                        enableDdiPkModulation = !enableDdiPkModulation
                                        calibratedResult = null
                                        calibratedSim = null
                                    },
                                )
                            }
                        }

                        ddiEvaluation.findings.forEach { finding ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = finding.summary,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = c.ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    QuietPill(
                                        text = finding.severity.zhLabel(),
                                        rose = finding.severity == DdiSeverity.HIGH,
                                        highlighted = finding.severity == DdiSeverity.MODERATE,
                                    )
                                    QuietPill(text = finding.provenance.zhLabel())
                                    finding.enzyme?.let { QuietPill(text = it) }
                                }
                                Text(
                                    text = finding.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkSecondary,
                                )
                            }
                        }

                        Text(
                            text = "仅供参考与药理观察，基于文献与简化模型外推，不构成临床诊断或剂量调整建议。",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkTertiary,
                        )
                    },
                )
            }
        }

        // Focused Drug Details: Blood Concentration Metrics + Lab Calibration ONLY
        singleAutoSeries?.let { target ->
            val targetSim = if (focusedSeries != null && calibratedSim != null) calibratedSim!! else target.result
            val targetObs = pkObservations.filter { it.medicationInstanceId == target.medication.id }

            item {
                val m = targetSim.metrics
                val rows = buildList {
                    add("窗口峰值 Cmax" to "${fmtNum(m.cmax)} ${targetSim.concentrationUnit}")
                    m.ctrough?.let { add("谷浓度 Ctrough" to "${fmtNum(it)} ${targetSim.concentrationUnit}") }
                    m.cssAvg?.let { add("稳态均值 Css,avg" to "${fmtNum(it)} ${targetSim.concentrationUnit}") }
                    add("曲线下面积 AUC" to "${fmtNum(m.aucWindow)} ${targetSim.concentrationUnit}·h")
                    m.accumulationRatio?.let { add("蓄积比 Rac" to "${fmtNum(it)}×") }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    rows.forEachIndexed { idx, (label, value) ->
                        QuietSegmentedRow(
                            index = idx,
                            count = rows.size,
                            title = label,
                            value = value,
                            valueColor = c.inkSecondary,
                        )
                    }
                }
            }

            // Lab calibration & snapshot actions (compact)
            item {
                QuietPlate {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuietPrimaryButton(
                            text = "化验校准",
                            onClick = {
                                if (targetObs.isEmpty()) {
                                    showLabInput = true
                                    calNotice = "请先录入化验血药浓度"
                                    return@QuietPrimaryButton
                                }
                                val obsPoints = targetObs.mapNotNull { obs ->
                                    val raw = obs.concentration.value.raw.toDoubleOrNull() ?: return@mapNotNull null
                                    val mgL = PkUnitConverter.toMgPerLiter(raw, obs.concentration.unit)
                                        ?: return@mapNotNull null
                                    PkObservationPoint(
                                        timeHours = (obs.sampledAt.epochMillis - nowAnchor.epochMillis) / 3_600_000.0,
                                        concentrationMgPerLiter = mgL,
                                        displayConcentration = raw,
                                        displayUnit = obs.concentration.unit,
                                        observationId = obs.id.value,
                                    )
                                }
                                val weight = parsedWeight ?: savedBodyWeightKg ?: 70.0
                                val cal = MapBayesianCalibrator.calibrate(
                                    PkCalibrationRequest(
                                        priorProfile = target.profile,
                                        doses = target.doseEvents,
                                        observations = obsPoints,
                                        covariates = PkPatientCovariates(bodyWeightKg = weight),
                                    )
                                )
                                calibratedResult = cal
                                if (!cal.calibrated) {
                                    calNotice = cal.warnings.joinToString("；")
                                    return@QuietPrimaryButton
                                }
                                calNotice = null
                                focusedMedId = target.medication.id
                                calibratedSim = PkEngine.simulate(
                                    PkSimulationRequest(
                                        profile = cal.calibratedProfile,
                                        doses = target.doseEvents,
                                        covariates = PkPatientCovariates(bodyWeightKg = weight),
                                        startHours = -windowPreset.hours * 0.25,
                                        endHours = windowPreset.hours * 0.75,
                                        sampleCount = 160,
                                        monteCarloSamples = 60,
                                        isMapCalibrated = true,
                                    )
                                )
                            },
                            enabled = enabled,
                        )
                        QuietTonalButton(
                            text = if (showLabInput) "收起化验" else "录入化验 (${targetObs.size})",
                            onClick = { showLabInput = !showLabInput },
                            enabled = enabled,
                        )
                        QuietTonalButton(
                            text = "存快照",
                            onClick = {
                                scope.launch {
                                    onSaveCurveSnapshot(
                                        PkCurveSnapshot(
                                            id = EntityId.random(),
                                            medicationInstanceId = target.medication.id,
                                            tier = targetSim.tier,
                                            confidenceBadge = targetSim.confidenceBadge,
                                            concentrationUnit = targetSim.concentrationUnit,
                                            cmax = targetSim.metrics.cmax,
                                            tmaxHours = targetSim.metrics.tmaxHours,
                                            ctrough = targetSim.metrics.ctrough,
                                            aucWindow = targetSim.metrics.aucWindow,
                                            cssAvg = targetSim.metrics.cssAvg,
                                            accumulationRatio = targetSim.metrics.accumulationRatio,
                                            generatedAt = RecordedTime.now(),
                                        )
                                    )
                                }
                            },
                            enabled = enabled,
                        )
                    }

                    calNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.rose) }

                    calibratedResult?.takeIf { it.calibrated }?.let { cal ->
                        Text(
                            text = "CL ×${fmtNum(cal.clMultiplier)} · V1 ×${fmtNum(cal.v1Multiplier)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.inkBlue,
                        )
                        cal.observationFits.forEach { fit ->
                            Text(
                                text = "实测 ${fmtNum(fit.observedDisplay)} ${fit.displayUnit} · 误差 ${fmtSignedPct(fit.priorErrorPercent)} → ${fmtSignedPct(fit.posteriorErrorPercent)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary,
                            )
                        }
                        cal.warnings.forEach { w ->
                            Text(w, style = MaterialTheme.typography.bodySmall, color = c.rose)
                        }
                        QuietPrimaryButton(
                            text = "保存校准结果到药库",
                            onClick = {
                                scope.launch {
                                    val toSave = cal.calibratedProfile.copy(
                                        id = if (target.profile.source == PkParameterSource.USER_CUSTOM) {
                                            target.profile.id
                                        } else {
                                            EntityId.random()
                                        },
                                        medicationInstanceId = target.medication.id,
                                        catalogDrugId = null,
                                        source = PkParameterSource.USER_CUSTOM,
                                    )
                                    onSaveUserProfile(toSave)
                                    calibratedResult = null
                                    calibratedSim = null
                                    refreshNonce++
                                }
                            },
                        )
                    }

                    AnimatedVisibility(visible = showLabInput) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuietTextField(obsValue, { obsValue = it }, "血药浓度", Modifier.weight(1f))
                                QuietTextField(obsUnit, { obsUnit = it }, "单位", Modifier.weight(0.75f))
                            }
                            QuietDateTimePicker(
                                title = "采样时间",
                                onTimeChange = { obsSampledAt = it },
                                resetKey = obsPickerResetNonce,
                            )
                            QuietTextField(obsNotes, { obsNotes = it }, "备注（可选）")
                            QuietTonalButton(
                                text = "保存化验点",
                                onClick = {
                                    val sampledAt = obsSampledAt ?: return@QuietTonalButton
                                    scope.launch {
                                        onAddObservation(target.medication, obsValue, obsUnit, sampledAt, obsNotes)
                                        obsValue = ""
                                        obsNotes = ""
                                        obsPickerResetNonce++
                                        refreshNonce++
                                    }
                                },
                                enabled = enabled && obsValue.isNotBlank() && obsUnit.isNotBlank() && obsSampledAt != null,
                            )
                            targetObs.forEach { obs ->
                                val agoH = (nowAnchor.epochMillis - obs.sampledAt.epochMillis) / 3_600_000.0
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${obs.sampledAt.toLocalParts().formatShortDateTime()} (${fmtNum(agoH)}h前) · ${obs.concentration.value.raw} ${obs.concentration.unit}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.ink,
                                    )
                                    QuietDeleteButton(
                                        onClick = {
                                            scope.launch {
                                                onDeleteObservation(obs.id)
                                                refreshNonce++
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Persistable body weight covariate setting
        item {
            BodyWeightSettingRow(
                bodyWeightText = bodyWeightText,
                savedBodyWeightKg = savedBodyWeightKg,
                parsedWeight = parsedWeight,
                weightIsModified = weightIsModified,
                enabled = enabled,
                onValueChange = { bodyWeightText = it },
                onSave = { validWeight ->
                    scope.launch {
                        onSaveBodyWeight(validWeight)
                        refreshNonce++
                    }
                },
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun BodyWeightSettingRow(
    bodyWeightText: String,
    savedBodyWeightKg: Double?,
    parsedWeight: Double?,
    weightIsModified: Boolean,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onSave: (Double) -> Unit,
) {
    val c = QLColors
    val displayValue = when {
        weightIsModified && parsedWeight != null -> "${fmtNum(parsedWeight)} kg · 未保存"
        savedBodyWeightKg != null -> "${fmtNum(savedBodyWeightKg)} kg"
        else -> "默认 70 kg"
    }
    QuietSegmentedRow(
        index = 0,
        count = 1,
        title = "体重异速缩放",
        value = displayValue,
        valueColor = if (weightIsModified) c.rose else c.inkSecondary,
        expandedContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuietTextField(
                    value = bodyWeightText,
                    onValueChange = onValueChange,
                    label = "体重 (kg)",
                    modifier = Modifier.weight(1f),
                )
                QuietPrimaryButton(
                    text = "保存体重",
                    onClick = { parsedWeight?.let(onSave) },
                    enabled = enabled && parsedWeight != null,
                )
            }
            if (bodyWeightText.isNotBlank() && parsedWeight == null) {
                Text("请输入 1–500 之间的有效体重（kg）", style = MaterialTheme.typography.bodySmall, color = c.rose)
            }
        },
    )
}

@Composable
private fun QuietMultiDrugChart(
    allSeries: List<ActiveDrugCurveSeries>,
    focusedSeries: ActiveDrugCurveSeries?,
    calibratedSim: PkSimulationResult?,
    obsPoints: List<Pair<Double, Double>>,
    axisTicks: List<CurveAxisTick>,
    eventMarkers: List<CurveEventMarker>,
    probedTimeHours: Double?,
    onProbeTimeChange: (Double?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = QLColors
    val refPointsForInput = calibratedSim?.points ?: focusedSeries?.result?.points ?: allSeries.firstOrNull()?.result?.points
    val inputMinT = refPointsForInput?.firstOrNull()?.timeHours ?: 0.0
    val inputMaxT = max(refPointsForInput?.lastOrNull()?.timeHours ?: 1.0, inputMinT + 1e-6)

    Canvas(
        modifier = modifier
            .pointerInput(inputMinT, inputMaxT) {
                fun xToTime(xPx: Float): Double {
                    val padX = 8.dp.toPx()
                    val plotW = (size.width - 2 * padX).coerceAtLeast(1f)
                    val frac = ((xPx - padX) / plotW).coerceIn(0f, 1f).toDouble()
                    return inputMinT + frac * (inputMaxT - inputMinT)
                }
                detectTapGestures(
                    onTap = { offset -> onProbeTimeChange(xToTime(offset.x)) },
                    onDoubleTap = { onProbeTimeChange(null) },
                )
            }
            .pointerInput(inputMinT, inputMaxT) {
                fun xToTime(xPx: Float): Double {
                    val padX = 8.dp.toPx()
                    val plotW = (size.width - 2 * padX).coerceAtLeast(1f)
                    val frac = ((xPx - padX) / plotW).coerceIn(0f, 1f).toDouble()
                    return inputMinT + frac * (inputMaxT - inputMinT)
                }
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onProbeTimeChange(xToTime(change.position.x))
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val padX = 8.dp.toPx()
        val padTop = 14.dp.toPx()
        val padBottom = 12.dp.toPx()
        val plotW = (w - 2 * padX).coerceAtLeast(1f)
        val plotH = (h - padTop - padBottom).coerceAtLeast(1f)

        val refPoints = calibratedSim?.points ?: focusedSeries?.result?.points ?: allSeries.first().result.points
        if (refPoints.size < 2) return@Canvas

        val minT = refPoints.first().timeHours
        val maxT = max(refPoints.last().timeHours, minT + 1e-6)
        fun xOf(t: Double): Float = padX + (((t - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f)) * plotW

        // Dashed horizontal Hairline gridlines (25%, 50%, 75%)
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()), 0f)
        for (step in 1..3) {
            val y = padTop + plotH * (step / 4f)
            drawLine(c.hairline, Offset(padX, y), Offset(padX + plotW, y), 1.dp.toPx(), pathEffect = dash)
        }

        // Bottom X-axis baseline
        val axisY = padTop + plotH
        drawLine(c.hairline, Offset(padX, axisY), Offset(padX + plotW, axisY), 1.2.dp.toPx())

        // Vertical clock-aligned dashed gridlines + crisp bottom tick marks
        val tickLen = 5.dp.toPx()
        axisTicks.forEach { tick ->
            val x = padX + tick.fraction.coerceIn(0f, 1f) * plotW
            drawLine(
                color = c.hairline.copy(alpha = 0.65f),
                start = Offset(x, padTop),
                end = Offset(x, axisY),
                strokeWidth = 0.9.dp.toPx(),
                pathEffect = dash,
            )
            drawLine(
                color = c.inkTertiary.copy(alpha = 0.7f),
                start = Offset(x, axisY),
                end = Offset(x, axisY + tickLen),
                strokeWidth = 1.2.dp.toPx(),
            )
        }

        // Vertical "Now" (t = 0) highlighted reference line + anchor dot on X-axis
        if (0.0 in minT..maxT) {
            val xNow = xOf(0.0)
            drawLine(
                color = c.inkBlue.copy(alpha = 0.55f),
                start = Offset(xNow, padTop),
                end = Offset(xNow, axisY + tickLen),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f),
            )
            drawCircle(c.inkBlue, radius = 3.dp.toPx(), center = Offset(xNow, axisY))
        }

        // Co-axial Dose (bottom InkBlue triangle), Planned Dose (Rose outline triangle), & Effect (top Rose diamond) event markers
        val triHalf = 4.dp.toPx()
        val triH = 6.dp.toPx()
        val diaR = 4.dp.toPx()
        eventMarkers.forEach { ev ->
            if (ev.timeHours in minT..maxT) {
                val x = xOf(ev.timeHours)
                if (!ev.isEffect) {
                    val tri = Path().apply {
                        moveTo(x, axisY - triH)
                        lineTo(x - triHalf, axisY)
                        lineTo(x + triHalf, axisY)
                        close()
                    }
                    if (ev.isPlanned) {
                        drawPath(tri, color = c.rose.copy(alpha = 0.85f), style = Stroke(1.3.dp.toPx()))
                    } else {
                        drawPath(tri, color = c.inkBlue.copy(alpha = 0.78f))
                    }
                } else {
                    val cy = padTop + diaR
                    val diamond = Path().apply {
                        moveTo(x, cy - diaR)
                        lineTo(x + diaR, cy)
                        lineTo(x, cy + diaR)
                        lineTo(x - diaR, cy)
                        close()
                    }
                    drawPath(diamond, color = c.rose.copy(alpha = 0.85f))
                }
            }
        }

        // Mode A: Single drug focused (or only 1 active drug) -> exact scale + confidence bands + lab dots
        if (focusedSeries != null) {
            val mainSim = calibratedSim ?: focusedSeries.result
            val pts = mainSim.points
            val priorPts = when {
                calibratedSim != null && !focusedSeries.result.isRelativeMode -> focusedSeries.result.points
                calibratedSim == null && focusedSeries.baselineResult != null -> focusedSeries.baselineResult.points
                else -> null
            }
            val maxPrior = priorPts?.maxOfOrNull { it.median } ?: 0.0
            val maxMain = pts.maxOf { max(it.p95 ?: it.median, it.metaboliteMedian ?: 0.0) }
            val maxObs = obsPoints.maxOfOrNull { it.second } ?: 0.0
            val maxY = max(max(maxMain, maxPrior), maxObs).coerceAtLeast(1e-6) * 1.08
            fun yOf(v: Double): Float = padTop + plotH - ((v / maxY).toFloat().coerceIn(0f, 1f)) * plotH

            val seriesColor = focusedSeries.color
            val hasBands = pts.any { it.p05 != null && it.p95 != null }
            if (hasBands) {
                val band90 = Path().apply {
                    pts.forEachIndexed { idx, p ->
                        val x = xOf(p.timeHours)
                        val y = yOf(p.p95 ?: p.median)
                        if (idx == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    for (i in pts.indices.reversed()) {
                        lineTo(xOf(pts[i].timeHours), yOf(pts[i].p05 ?: pts[i].median))
                    }
                    close()
                }
                drawPath(band90, color = seriesColor.copy(alpha = 0.11f))

                val band50 = Path().apply {
                    pts.forEachIndexed { idx, p ->
                        val x = xOf(p.timeHours)
                        val y = yOf(p.p75 ?: p.median)
                        if (idx == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    for (i in pts.indices.reversed()) {
                        lineTo(xOf(pts[i].timeHours), yOf(pts[i].p25 ?: pts[i].median))
                    }
                    close()
                }
                drawPath(band50, color = seriesColor.copy(alpha = 0.18f))
            } else {
                val area = Path().apply {
                    moveTo(xOf(pts.first().timeHours), axisY)
                    pts.forEach { p -> lineTo(xOf(p.timeHours), yOf(p.median)) }
                    lineTo(xOf(pts.last().timeHours), axisY)
                    close()
                }
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(
                        colors = listOf(seriesColor.copy(alpha = 0.16f), Color.Transparent),
                        startY = padTop,
                        endY = axisY,
                    ),
                )
            }

            // Prior dashed Rose curve when calibrated
            if (priorPts != null && priorPts.size >= 2) {
                val pPath = Path().apply {
                    priorPts.forEachIndexed { idx, p ->
                        if (idx == 0) moveTo(xOf(p.timeHours), yOf(p.median))
                        else lineTo(xOf(p.timeHours), yOf(p.median))
                    }
                }
                drawPath(
                    path = pPath,
                    color = c.rose,
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()), 0f),
                    ),
                )
            }

            // Main median curve
            val mainPath = Path().apply {
                pts.forEachIndexed { idx, p ->
                    if (idx == 0) moveTo(xOf(p.timeHours), yOf(p.median))
                    else lineTo(xOf(p.timeHours), yOf(p.median))
                }
            }
            drawPath(mainPath, seriesColor, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Current-time dot on curve
            if (0.0 in minT..maxT) {
                val curY = yOf(interpolateAtTime(pts, 0.0))
                drawCircle(c.plate, radius = 5.5.dp.toPx(), center = Offset(xOf(0.0), curY))
                drawCircle(seriesColor, radius = 3.6.dp.toPx(), center = Offset(xOf(0.0), curY))
            }

            // Real lab samples
            obsPoints.forEach { (t, v) ->
                if (t in minT..maxT) {
                    val center = Offset(xOf(t), yOf(v))
                    drawCircle(c.plate, radius = 6.dp.toPx(), center = center)
                    drawCircle(c.rose, radius = 4.dp.toPx(), center = center)
                }
            }

            // Interactive scrub crosshair + highlight dot
            val probeT = probedTimeHours
            if (probeT != null && probeT in minT..maxT) {
                val px = xOf(probeT)
                drawLine(c.ink.copy(alpha = 0.55f), Offset(px, padTop), Offset(px, axisY), 1.4.dp.toPx())
                val py = yOf(interpolateAtTime(pts, probeT))
                drawCircle(c.plate, radius = 7.dp.toPx(), center = Offset(px, py))
                drawCircle(c.ink, radius = 4.5.dp.toPx(), center = Offset(px, py))
            }
        } else {
            // Mode B: Multi-drug simultaneous overlay (each active drug normalized to its own visible peak 0..100%)
            val probeT = probedTimeHours?.takeIf { it in minT..maxT }
            if (probeT != null) {
                val px = xOf(probeT)
                drawLine(c.ink.copy(alpha = 0.55f), Offset(px, padTop), Offset(px, axisY), 1.4.dp.toPx())
            }
            allSeries.forEach { series ->
                val pts = series.result.points
                if (pts.size < 2) return@forEach
                val scaleMax = (pts.maxOfOrNull { it.median } ?: 1.0).coerceAtLeast(1e-6) * 1.08
                fun yNorm(v: Double): Float = padTop + plotH - ((v / scaleMax).toFloat().coerceIn(0f, 1f)) * plotH

                val path = Path().apply {
                    pts.forEachIndexed { idx, p ->
                        if (idx == 0) moveTo(xOf(p.timeHours), yNorm(p.median))
                        else lineTo(xOf(p.timeHours), yNorm(p.median))
                    }
                }
                drawPath(path, series.color, style = Stroke(2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

                if (0.0 in minT..maxT) {
                    val curY = yNorm(series.currentConcentration)
                    drawCircle(c.plate, radius = 5.dp.toPx(), center = Offset(xOf(0.0), curY))
                    drawCircle(series.color, radius = 3.2.dp.toPx(), center = Offset(xOf(0.0), curY))
                }
                if (probeT != null) {
                    val py = yNorm(interpolateAtTime(pts, probeT))
                    drawCircle(c.plate, radius = 6.5.dp.toPx(), center = Offset(xOf(probeT), py))
                    drawCircle(series.color, radius = 4.2.dp.toPx(), center = Offset(xOf(probeT), py))
                }
            }
        }
    }
}

/**
 * Places clock-aligned tick labels directly beneath their corresponding vertical tick marks,
 * clamping to chart edges and skipping overlapping labels cleanly on narrow mobile widths.
 */
@Composable
private fun QuietTimeAxisLabels(
    ticks: List<CurveAxisTick>,
    nowFraction: Double,
    nowTimeText: String,
    modifier: Modifier = Modifier,
) {
    val c = QLColors
    Layout(
        modifier = modifier,
        content = {
            ticks.forEach { tick ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = tick.primaryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.inkSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                    tick.secondaryLabel?.let { sub ->
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkTertiary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
            }
            // Final child: "现在" marker aligned to t = 0 if space permits, or used as fallback
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "现在",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.inkBlue,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
                Text(
                    text = nowTimeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkBlue.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val padPx = 8.dp.roundToPx()
        val plotW = (width - 2 * padPx).coerceAtLeast(1)
        val minGapPx = 6.dp.roundToPx()

        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val maxH = placeables.maxOfOrNull { it.height } ?: 0

        layout(width, maxH) {
            // Place the "现在" label first with top priority so the current time is always crystal clear
            val nowPlaceable = placeables.lastOrNull()
            val placedRanges = mutableListOf<IntRange>()
            if (nowPlaceable != null) {
                val centerX = padPx + (nowFraction.coerceIn(0.0, 1.0) * plotW).roundToInt()
                val x = (centerX - nowPlaceable.width / 2).coerceIn(0, (width - nowPlaceable.width).coerceAtLeast(0))
                nowPlaceable.placeRelative(x, 0)
                placedRanges += (x - minGapPx)..(x + nowPlaceable.width + minGapPx)
            }

            // Place clock ticks wherever they do not collide with "现在" or previously placed ticks
            ticks.forEachIndexed { idx, tick ->
                val p = placeables.getOrNull(idx) ?: return@forEachIndexed
                val centerX = padPx + (tick.fraction.coerceIn(0f, 1f) * plotW).roundToInt()
                val x = (centerX - p.width / 2).coerceIn(0, (width - p.width).coerceAtLeast(0))
                val range = x..(x + p.width)
                val collides = placedRanges.any { existing -> range.first <= existing.last && range.last >= existing.first }
                if (!collides) {
                    p.placeRelative(x, 0)
                    placedRanges += (x - minGapPx)..(x + p.width + minGapPx)
                }
            }
        }
    }
}

private fun buildClockAxisTicks(
    nowAnchor: RecordedTime,
    startHours: Double,
    endHours: Double,
    preset: CurveWindowPreset,
): List<CurveAxisTick> {
    val span = (endHours - startHours).coerceAtLeast(1e-6)
    val startMillis = nowAnchor.epochMillis + (startHours * 3_600_000.0).toLong()
    val endMillis = nowAnchor.epochMillis + (endHours * 3_600_000.0).toLong()

    val stepHours = when (preset) {
        CurveWindowPreset.H24 -> 6
        CurveWindowPreset.H48 -> 12
        CurveWindowPreset.H72 -> 12
        CurveWindowPreset.D7 -> 24
    }
    val stepMillis = stepHours * 3_600_000L

    val startParts = RecordedTime(startMillis, nowAnchor.zoneId).toLocalParts()
    val baseMidnight = localPartsToRecordedTime(
        startParts.copy(hour = 0, minute = 0),
        nowAnchor.zoneId,
    )?.epochMillis ?: startMillis

    var cursor = baseMidnight
    while (cursor < startMillis) {
        cursor += stepMillis
    }

    val ticks = mutableListOf<CurveAxisTick>()
    var lastDayKey: String? = null
    while (cursor <= endMillis) {
        val relH = (cursor - nowAnchor.epochMillis) / 3_600_000.0
        val frac = ((relH - startHours) / span).toFloat()
        val parts = RecordedTime(cursor, nowAnchor.zoneId).toLocalParts()
        val dayKey = parts.formatMonthDay()
        val isNewDay = lastDayKey == null || dayKey != lastDayKey
        lastDayKey = dayKey

        val (primary, secondary) = when (preset) {
            CurveWindowPreset.D7 -> {
                val relDays = (relH / 24.0).roundToInt()
                val relText = when {
                    relDays == 0 -> "今日"
                    relDays > 0 -> "+${relDays}天"
                    else -> "${relDays}天"
                }
                dayKey to relText
            }
            else -> {
                val relRounded = relH.roundToInt()
                val relText = if (relRounded >= 0) "+${relRounded}h" else "${relRounded}h"
                val sub = if (isNewDay || parts.hour == 0) dayKey else relText
                parts.formatTime() to sub
            }
        }

        ticks += CurveAxisTick(
            timeHours = relH,
            fraction = frac,
            primaryLabel = primary,
            secondaryLabel = secondary,
        )
        cursor += stepMillis
    }
    return ticks
}

private fun interpolateAtTime(points: List<PkCurvePoint>, targetTime: Double): Double {
    if (points.isEmpty()) return 0.0
    if (targetTime <= points.first().timeHours) return points.first().median
    if (targetTime >= points.last().timeHours) return points.last().median
    for (i in 0 until points.size - 1) {
        val a = points[i]
        val b = points[i + 1]
        if (targetTime in a.timeHours..b.timeHours) {
            val dt = b.timeHours - a.timeHours
            if (dt <= 1e-12) return a.median
            val frac = (targetTime - a.timeHours) / dt
            return a.median + (b.median - a.median) * frac
        }
    }
    return points.last().median
}
