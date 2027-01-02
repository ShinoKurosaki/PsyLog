package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.serialization.Serializable

@Serializable
data class CatalogImportPackage(
    val sourceName: String = "manual-json",
    val sourceVersion: String? = null,
    val items: List<CatalogDrugDto> = emptyList()
)

@Serializable
data class CatalogDrugDto(
    val id: String? = null,
    val displayName: String = "",
    val genericName: String = "",
    val systematicName: String? = null,
    val casNumber: String? = null,
    val dosageForm: String? = null,
    val aliases: List<DrugAliasDto> = emptyList(),
    val activityClasses: List<String> = emptyList(),
    val pharmacology: PharmacologyDto = PharmacologyDto(),
    val toxicology: ToxicologyDto = ToxicologyDto(),
    val effects: EffectsDto = EffectsDto(),
    val ddiProfile: DrugDdiProfileDto? = null,
    val evidenceSources: List<EvidenceSourceDto> = emptyList(),
    val pkProfiles: List<PkProfileDto> = emptyList()
)

@Serializable
data class DrugAliasDto(
    val alias: String,
    val type: String = "OTHER",
    val language: String? = null
)

@Serializable
data class PharmacologyDto(
    val markdown: String? = null,
    val targets: List<DrugTargetDto> = emptyList()
)

@Serializable
data class DrugTargetDto(
    val name: String,
    val type: String? = null,
    val action: String? = null,
    val affinity: String? = null
)

@Serializable
data class ToxicologyDto(
    val markdown: String? = null
)

@Serializable
data class EffectsDto(
    val markdown: String? = null,
    val entries: List<DrugEffectDto> = emptyList()
)

@Serializable
data class DrugEffectDto(
    val category: String = "OTHER",
    val name: String,
    val description: String? = null
)

@Serializable
data class EvidenceSourceDto(
    val id: String? = null,
    val section: String = "GENERAL",
    val citation: String,
    val url: String? = null,
    val license: String? = null
)

@Serializable
data class PkProfileDto(
    val id: String? = null,
    val route: String = "ORAL",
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
    val metabolite: PkMetaboliteDto? = null,
    val nonlinear: PkNonlinearDto? = null,
    val nca: PkNcaDto = PkNcaDto(),
    val iiv: PkIivDto? = null,
    val referenceWeightKg: Double = 70.0,
    val evidenceSourceId: String? = null,
    val notes: String? = null
)

@Serializable
data class PkMetaboliteDto(
    val name: String,
    val kMetPerHour: Double,
    val vmLiters: Double,
    val clmLitersPerHour: Double
)

@Serializable
data class PkNonlinearDto(
    val vmaxMgPerHour: Double,
    val kmMgPerLiter: Double
)

@Serializable
data class PkNcaDto(
    val halfLifeHours: Double? = null,
    val tmaxHours: Double? = null,
    val referenceDoseMg: Double? = null,
    val referenceCmax: Double? = null,
    val referenceAucInf: Double? = null,
    val concentrationUnit: String = "ng/mL"
)

@Serializable
data class PkIivDto(
    val clCvPercent: Double? = null,
    val v1CvPercent: Double? = null,
    val kaCvPercent: Double? = null,
    val q2CvPercent: Double? = null,
    val v2CvPercent: Double? = null
)

@Serializable
data class DrugDdiProfileDto(
    val substrates: List<DrugEnzymeSubstrateDto> = emptyList(),
    val modifiers: List<DrugEnzymeModifierDto> = emptyList(),
    val pdRiskTags: List<String> = emptyList(),
    val evidenceSourceId: String? = null,
    val notes: String? = null
)

@Serializable
data class DrugEnzymeSubstrateDto(
    val enzyme: String,
    val fm: Double? = null,
    val role: String = "MAJOR",
    val isProdrugActivation: Boolean = false
)

@Serializable
data class DrugEnzymeModifierDto(
    val enzyme: String,
    val action: String,
    val kiMgPerLiter: Double? = null,
    val foldEffect: Double? = null
)
