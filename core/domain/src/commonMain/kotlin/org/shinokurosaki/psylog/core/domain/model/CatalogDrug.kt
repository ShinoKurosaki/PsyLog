package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime

enum class AliasType {
    BRAND,
    COMMON,
    LOCALIZED,
    ABBREVIATION,
    OTHER
}

data class DrugAlias(
    val alias: String,
    val type: AliasType = AliasType.OTHER,
    val language: String? = null
)

data class DrugTarget(
    val name: String,
    val type: String? = null,
    val action: String? = null,
    val affinity: String? = null
)

data class PharmacologyProfile(
    val markdown: String? = null,
    val targets: List<DrugTarget> = emptyList()
)

data class ToxicologyProfile(
    val markdown: String? = null
)

enum class EffectCategory {
    THERAPEUTIC,
    SUBJECTIVE,
    ADVERSE,
    TOXIC,
    OTHER
}

data class DrugEffectEntry(
    val category: EffectCategory,
    val name: String,
    val description: String? = null
)

data class EffectsProfile(
    val markdown: String? = null,
    val entries: List<DrugEffectEntry> = emptyList()
)

enum class EvidenceSection {
    GENERAL,
    PHARMACOLOGY,
    TOXICOLOGY,
    EFFECTS
}

data class CatalogEvidenceRef(
    val id: EntityId,
    val section: EvidenceSection,
    val citation: String,
    val url: String? = null,
    val license: String? = null
)

data class CatalogImportBatch(
    val id: EntityId,
    val sourceName: String,
    val sourceVersion: String?,
    val itemCount: Int,
    val importedAt: RecordedTime
)

data class CatalogDrug(
    val id: EntityId,
    val genericName: String,
    val displayName: String,
    val systematicName: String? = null,
    val casNumber: String? = null,
    val dosageForm: String? = null,
    val aliases: List<DrugAlias> = emptyList(),
    val activityClasses: List<String> = emptyList(),
    val pharmacology: PharmacologyProfile = PharmacologyProfile(),
    val toxicology: ToxicologyProfile = ToxicologyProfile(),
    val effects: EffectsProfile = EffectsProfile(),
    val ddiProfile: DrugDdiProfile? = null,
    val evidenceSources: List<CatalogEvidenceRef> = emptyList(),
    val updatedAt: RecordedTime
)
