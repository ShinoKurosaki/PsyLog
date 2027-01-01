package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

enum class PkParameterSource {
    CATALOG_BUNDLED,
    USER_CUSTOM
}

enum class PkAbsorptionModel {
    FIRST_ORDER,
    ZERO_ORDER,
    TRANSIT_COMPARTMENTS,
    INSTANT_BOLUS
}

enum class PkConfidenceTier {
    MAP_BAYESIAN_CALIBRATED,
    POP_PK_LITERATURE,
    DETERMINISTIC_COMPARTMENT,
    NCA_INVERTED,
    RELATIVE_TREND,
    HALF_LIFE_APPROX
}

enum class ParameterProvenance {
    CALIBRATED_FROM_LAB,
    LITERATURE_MEASURED,
    USER_ENTERED,
    DERIVED_FROM_NCA,
    ESTIMATED_EMPIRICAL
}

data class PkCompartmentParams(
    val v1Liters: Double? = null,
    val clLitersPerHour: Double? = null,
    val v2Liters: Double? = null,
    val q2LitersPerHour: Double? = null,
    val v3Liters: Double? = null,
    val q3LitersPerHour: Double? = null,
    val isApparentOverF: Boolean = true
)

data class PkAbsorptionParams(
    val model: PkAbsorptionModel = PkAbsorptionModel.FIRST_ORDER,
    val kaPerHour: Double? = null,
    val bioavailabilityF: Double? = null,
    val lagTimeHours: Double? = null,
    val infusionDurationHours: Double? = null,
    val transitCount: Int? = null,
    val transitRatePerHour: Double? = null
)

data class PkMetaboliteParams(
    val name: String,
    val kMetPerHour: Double,
    val vmLiters: Double,
    val clmLitersPerHour: Double
)

data class PkNonlinearParams(
    val vmaxMgPerHour: Double,
    val kmMgPerLiter: Double
)

data class PkNcaParams(
    val halfLifeHours: Double? = null,
    val tmaxHours: Double? = null,
    val referenceDoseMg: Double? = null,
    val referenceCmax: Double? = null,
    val referenceAucInf: Double? = null,
    val concentrationUnit: String = "ng/mL"
)

data class PkIivParams(
    val clCvPercent: Double? = null,
    val v1CvPercent: Double? = null,
    val kaCvPercent: Double? = null,
    val q2CvPercent: Double? = null,
    val v2CvPercent: Double? = null
)

data class PkParameterProfile(
    val id: EntityId,
    val source: PkParameterSource,
    val catalogDrugId: EntityId? = null,
    val medicationInstanceId: EntityId? = null,
    val route: AdministrationRoute,
    val formulation: String? = null,
    val compartment: PkCompartmentParams = PkCompartmentParams(),
    val absorption: PkAbsorptionParams = PkAbsorptionParams(),
    val metabolite: PkMetaboliteParams? = null,
    val nonlinear: PkNonlinearParams? = null,
    val nca: PkNcaParams = PkNcaParams(),
    val iiv: PkIivParams? = null,
    val referenceWeightKg: Double = 70.0,
    val evidenceSourceId: EntityId? = null,
    val notes: String? = null,
    val updatedAt: RecordedTime
)

/**
 * Real laboratory-measured concentration observation (strictly separated from model simulations).
 */
data class PkObservation(
    val id: EntityId,
    val medicationInstanceId: EntityId,
    val doseRecordId: EntityId? = null,
    val concentration: Quantity,
    val sampledAt: RecordedTime,
    val notes: String? = null
)
