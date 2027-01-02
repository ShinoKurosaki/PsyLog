package org.shinokurosaki.psylog.integration.drugcatalog

import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.AliasType
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.CatalogEvidenceRef
import org.shinokurosaki.psylog.core.domain.model.CatalogImportBatch
import org.shinokurosaki.psylog.core.domain.model.DrugAlias
import org.shinokurosaki.psylog.core.domain.model.DrugDdiProfile
import org.shinokurosaki.psylog.core.domain.model.DrugEffectEntry
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeModifier
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeSubstrate
import org.shinokurosaki.psylog.core.domain.model.DrugTarget
import org.shinokurosaki.psylog.core.domain.model.EffectCategory
import org.shinokurosaki.psylog.core.domain.model.EffectsProfile
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.EvidenceSection
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.PharmacologyProfile
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkMetaboliteParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkNonlinearParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import org.shinokurosaki.psylog.core.domain.model.ToxicologyProfile
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository

data class CatalogImportReport(
    val batch: CatalogImportBatch?,
    val importedCount: Int,
    val importedPkProfileCount: Int = 0,
    val errors: List<String>
)

class DrugCatalogJsonImporter(
    private val repository: DrugCatalogRepository,
    private val pkProfileRepository: PkProfileRepository? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }

    suspend fun importJson(jsonContent: String): CatalogImportReport {
        val parsed = runCatching {
            json.decodeFromString(CatalogImportPackage.serializer(), jsonContent)
        }.getOrElse { error ->
            return CatalogImportReport(
                batch = null,
                importedCount = 0,
                errors = listOf("Invalid JSON format: ${error.message ?: "parse error"}")
            )
        }

        if (parsed.items.isEmpty()) {
            return CatalogImportReport(
                batch = null,
                importedCount = 0,
                errors = listOf("Package contains no items.")
            )
        }

        val now = RecordedTime.now()
        val errors = mutableListOf<String>()
        val validPairs = mutableListOf<Pair<CatalogDrug, List<PkProfileDto>>>()

        parsed.items.forEachIndexed { index, dto ->
            val displayName = dto.displayName.trim()
            val genericName = dto.genericName.trim()
            if (displayName.isEmpty() || genericName.isEmpty()) {
                errors += "Item[$index]: displayName and genericName are required."
                return@forEachIndexed
            }
            validPairs += dto.toDomain(now) to dto.pkProfiles
        }

        if (validPairs.isEmpty()) {
            return CatalogImportReport(
                batch = null,
                importedCount = 0,
                errors = errors
            )
        }

        val sourceName = parsed.sourceName.trim().ifEmpty { "manual-json" }
        val batch = repository.upsertBatch(
            drugs = validPairs.map { it.first },
            sourceName = sourceName,
            sourceVersion = parsed.sourceVersion?.trim()?.ifEmpty { null }
        )

        var pkProfileCount = 0
        if (pkProfileRepository != null) {
            for ((drug, pkDtos) in validPairs) {
                if (pkDtos.isEmpty()) continue
                val resolvedDrugId = drug.casNumber?.let { repository.getByCasNumber(it)?.id } ?: drug.id
                for (pkDto in pkDtos) {
                    pkProfileRepository.upsertCatalogProfile(pkDto.toDomain(resolvedDrugId, now))
                    pkProfileCount++
                }
            }
        }

        return CatalogImportReport(
            batch = batch,
            importedCount = validPairs.size,
            importedPkProfileCount = pkProfileCount,
            errors = errors
        )
    }

    fun schemaTemplateJson(): String {
        val template = CatalogImportPackage(
            sourceName = "psylog-bundled-catalog",
            sourceVersion = "0.1.0",
            items = listOf(
                CatalogDrugDto(
                    id = null,
                    displayName = "",
                    genericName = "",
                    systematicName = "",
                    casNumber = "",
                    dosageForm = "",
                    aliases = listOf(
                        DrugAliasDto(alias = "", type = "COMMON", language = "zh")
                    ),
                    activityClasses = listOf(""),
                    pharmacology = PharmacologyDto(
                        markdown = "",
                        targets = listOf(
                            DrugTargetDto(name = "", type = "", action = "", affinity = "")
                        )
                    ),
                    toxicology = ToxicologyDto(markdown = ""),
                    effects = EffectsDto(
                        markdown = "",
                        entries = listOf(
                            DrugEffectDto(category = "THERAPEUTIC", name = "", description = "")
                        )
                    ),
                    ddiProfile = DrugDdiProfileDto(
                        substrates = listOf(
                            DrugEnzymeSubstrateDto(enzyme = "CYP2D6", fm = 0.65, role = "MAJOR", isProdrugActivation = false)
                        ),
                        modifiers = listOf(
                            DrugEnzymeModifierDto(enzyme = "CYP1A2", action = "STRONG_INHIBITOR", kiMgPerLiter = null, foldEffect = 0.15)
                        ),
                        pdRiskTags = listOf("SEROTONERGIC"),
                        evidenceSourceId = "ev-001",
                        notes = ""
                    ),
                    evidenceSources = listOf(
                        EvidenceSourceDto(
                            id = "ev-001",
                            section = "PHARMACOLOGY",
                            citation = "",
                            url = "",
                            license = ""
                        )
                    ),
                    pkProfiles = listOf(
                        PkProfileDto(
                            id = null,
                            route = "ORAL",
                            formulation = "",
                            v1Liters = null,
                            clLitersPerHour = null,
                            v2Liters = null,
                            q2LitersPerHour = null,
                            v3Liters = null,
                            q3LitersPerHour = null,
                            isApparentOverF = true,
                            absorptionModel = "FIRST_ORDER",
                            kaPerHour = null,
                            bioavailabilityF = null,
                            lagTimeHours = null,
                            infusionDurationHours = null,
                            transitCount = null,
                            transitRatePerHour = null,
                            metabolite = null,
                            nonlinear = null,
                            nca = PkNcaDto(
                                halfLifeHours = null,
                                tmaxHours = null,
                                referenceDoseMg = null,
                                referenceCmax = null,
                                referenceAucInf = null,
                                concentrationUnit = "ng/mL"
                            ),
                            iiv = PkIivDto(
                                clCvPercent = null,
                                v1CvPercent = null,
                                kaCvPercent = null,
                                q2CvPercent = null,
                                v2CvPercent = null
                            ),
                            referenceWeightKg = 70.0,
                            evidenceSourceId = "ev-001",
                            notes = ""
                        )
                    )
                )
            )
        )
        return json.encodeToString(CatalogImportPackage.serializer(), template)
    }

    private fun CatalogDrugDto.toDomain(now: RecordedTime): CatalogDrug {
        val entityId = id?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId) ?: EntityId.random()
        return CatalogDrug(
            id = entityId,
            genericName = genericName.trim(),
            displayName = displayName.trim(),
            systematicName = systematicName?.trim()?.ifEmpty { null },
            casNumber = casNumber?.trim()?.ifEmpty { null },
            dosageForm = dosageForm?.trim()?.ifEmpty { null },
            aliases = aliases.mapNotNull { dto ->
                val trimmed = dto.alias.trim()
                if (trimmed.isEmpty()) {
                    null
                } else {
                    DrugAlias(
                        alias = trimmed,
                        type = enumOrDefault(dto.type, AliasType.OTHER),
                        language = dto.language?.trim()?.ifEmpty { null }
                    )
                }
            },
            activityClasses = activityClasses.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            pharmacology = PharmacologyProfile(
                markdown = pharmacology.markdown?.trim()?.ifEmpty { null },
                targets = pharmacology.targets.mapNotNull { t ->
                    val name = t.name.trim()
                    if (name.isEmpty()) {
                        null
                    } else {
                        DrugTarget(
                            name = name,
                            type = t.type?.trim()?.ifEmpty { null },
                            action = t.action?.trim()?.ifEmpty { null },
                            affinity = t.affinity?.trim()?.ifEmpty { null }
                        )
                    }
                }
            ),
            toxicology = ToxicologyProfile(
                markdown = toxicology.markdown?.trim()?.ifEmpty { null }
            ),
            effects = EffectsProfile(
                markdown = effects.markdown?.trim()?.ifEmpty { null },
                entries = effects.entries.mapNotNull { e ->
                    val name = e.name.trim()
                    if (name.isEmpty()) {
                        null
                    } else {
                        DrugEffectEntry(
                            category = enumOrDefault(e.category, EffectCategory.OTHER),
                            name = name,
                            description = e.description?.trim()?.ifEmpty { null }
                        )
                    }
                }
            ),
            ddiProfile = ddiProfile?.toDomain(),
            evidenceSources = evidenceSources.mapNotNull { ev ->
                val citation = ev.citation.trim()
                if (citation.isEmpty()) {
                    null
                } else {
                    CatalogEvidenceRef(
                        id = ev.id?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId) ?: EntityId.random(),
                        section = enumOrDefault(ev.section, EvidenceSection.GENERAL),
                        citation = citation,
                        url = ev.url?.trim()?.ifEmpty { null },
                        license = ev.license?.trim()?.ifEmpty { null }
                    )
                }
            },
            updatedAt = now
        )
    }

    private fun DrugDdiProfileDto.toDomain(): DrugDdiProfile? {
        val mapped = DrugDdiProfile(
            substrates = substrates.mapNotNull { s ->
                val enzyme = s.enzyme.trim()
                if (enzyme.isEmpty()) null else DrugEnzymeSubstrate(
                    enzyme = enzyme,
                    fm = s.fm?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0),
                    role = enumOrDefault(s.role, SubstrateRole.MAJOR),
                    isProdrugActivation = s.isProdrugActivation
                )
            },
            modifiers = modifiers.mapNotNull { m ->
                val enzyme = m.enzyme.trim()
                val action = runCatching {
                    EnzymeModifierAction.valueOf(m.action.trim().uppercase())
                }.getOrNull()
                if (enzyme.isEmpty() || action == null) null else DrugEnzymeModifier(
                    enzyme = enzyme,
                    action = action,
                    kiMgPerLiter = m.kiMgPerLiter?.takeIf { it.isFinite() && it > 0.0 },
                    foldEffect = m.foldEffect?.takeIf { it.isFinite() && it > 0.0 }
                )
            },
            pdRiskTags = pdRiskTags.mapNotNull { rawTag ->
                runCatching { PdRiskTag.valueOf(rawTag.trim().uppercase()) }.getOrNull()
            }.distinct(),
            evidenceSourceId = evidenceSourceId?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId),
            notes = notes?.trim()?.ifEmpty { null }
        )
        return if (mapped.isEmpty()) null else mapped
    }

    private fun PkProfileDto.toDomain(catalogDrugId: EntityId, now: RecordedTime): PkParameterProfile {
        val profileId = id?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId) ?: EntityId.random()
        return PkParameterProfile(
            id = profileId,
            source = PkParameterSource.CATALOG_BUNDLED,
            catalogDrugId = catalogDrugId,
            medicationInstanceId = null,
            route = enumOrDefault(route, AdministrationRoute.ORAL),
            formulation = formulation?.trim()?.ifEmpty { null },
            compartment = PkCompartmentParams(
                v1Liters = v1Liters,
                clLitersPerHour = clLitersPerHour,
                v2Liters = v2Liters,
                q2LitersPerHour = q2LitersPerHour,
                v3Liters = v3Liters,
                q3LitersPerHour = q3LitersPerHour,
                isApparentOverF = isApparentOverF
            ),
            absorption = PkAbsorptionParams(
                model = enumOrDefault(absorptionModel, PkAbsorptionModel.FIRST_ORDER),
                kaPerHour = kaPerHour,
                bioavailabilityF = bioavailabilityF,
                lagTimeHours = lagTimeHours,
                infusionDurationHours = infusionDurationHours,
                transitCount = transitCount,
                transitRatePerHour = transitRatePerHour
            ),
            metabolite = metabolite?.let {
                PkMetaboliteParams(
                    name = it.name.trim(),
                    kMetPerHour = it.kMetPerHour,
                    vmLiters = it.vmLiters,
                    clmLitersPerHour = it.clmLitersPerHour
                )
            },
            nonlinear = nonlinear?.let {
                PkNonlinearParams(
                    vmaxMgPerHour = it.vmaxMgPerHour,
                    kmMgPerLiter = it.kmMgPerLiter
                )
            },
            nca = PkNcaParams(
                halfLifeHours = nca.halfLifeHours,
                tmaxHours = nca.tmaxHours,
                referenceDoseMg = nca.referenceDoseMg,
                referenceCmax = nca.referenceCmax,
                referenceAucInf = nca.referenceAucInf,
                concentrationUnit = nca.concentrationUnit.trim().ifEmpty { "ng/mL" }
            ),
            iiv = iiv?.let {
                PkIivParams(
                    clCvPercent = it.clCvPercent,
                    v1CvPercent = it.v1CvPercent,
                    kaCvPercent = it.kaCvPercent,
                    q2CvPercent = it.q2CvPercent,
                    v2CvPercent = it.v2CvPercent
                )
            },
            referenceWeightKg = referenceWeightKg,
            evidenceSourceId = evidenceSourceId?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId),
            notes = notes?.trim()?.ifEmpty { null },
            updatedAt = now
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String, fallback: T): T {
        val normalized = raw.trim().uppercase()
        return enumValues<T>().firstOrNull { it.name == normalized } ?: fallback
    }
}

/**
 * Entry point for loading pre-release author-authored catalog JSON packs (e.g. from bundled resources).
 */
class BundledCatalogSeedLoader(
    private val importer: DrugCatalogJsonImporter,
    private val repository: DrugCatalogRepository? = null,
    private val pkProfileRepository: PkProfileRepository? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun loadBundledJsonIfPresent(jsonContent: String?): CatalogImportReport? {
        val payload = jsonContent?.trim() ?: return null
        if (payload.isEmpty()) return null
        return importer.importJson(payload)
    }

    /**
     * Imports the bundled catalog when it contains items and either:
     * 1. Has not yet been imported with the same `(sourceName, sourceVersion, itemCount)`, OR
     * 2. Local `drug_pk_profile` count is smaller than the bundled package's PK profile count
     *    (auto-heals multi-formulation profiles lost in earlier versions).
     */
    suspend fun loadBundledJsonIfNewer(jsonContent: String?): CatalogImportReport? {
        val payload = jsonContent?.trim() ?: return null
        if (payload.isEmpty()) return null
        val parsed = runCatching {
            json.decodeFromString(CatalogImportPackage.serializer(), payload)
        }.getOrNull() ?: return null
        if (parsed.items.isEmpty()) return null

        val sourceName = parsed.sourceName.trim().ifEmpty { "manual-json" }
        val sourceVersion = parsed.sourceVersion?.trim()?.ifEmpty { null }
        val expectedCount = parsed.items.size
        val expectedPkCount = parsed.items.sumOf { it.pkProfiles.size }.toLong()

        val missingPkProfiles = pkProfileRepository != null &&
            expectedPkCount > 0L &&
            pkProfileRepository.countCatalogProfiles() < expectedPkCount

        if (repository != null && !missingPkProfiles) {
            val alreadyImported = repository.getImportBatches().any { batch ->
                batch.sourceName == sourceName &&
                    batch.sourceVersion == sourceVersion &&
                    batch.itemCount == expectedCount
            }
            if (alreadyImported) return null
        }

        return importer.importJson(payload)
    }
}
