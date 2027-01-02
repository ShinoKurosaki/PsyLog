package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.catalog.Drug
import org.shinokurosaki.psylog.core.database.catalog.DrugCatalogDatabase
import org.shinokurosaki.psylog.core.domain.model.AliasType
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.CatalogEvidenceRef
import org.shinokurosaki.psylog.core.domain.model.CatalogImportBatch
import org.shinokurosaki.psylog.core.domain.model.DrugAlias
import org.shinokurosaki.psylog.core.domain.model.DrugEffectEntry
import org.shinokurosaki.psylog.core.domain.model.DrugTarget
import org.shinokurosaki.psylog.core.domain.model.EffectCategory
import org.shinokurosaki.psylog.core.domain.model.EffectsProfile
import org.shinokurosaki.psylog.core.domain.model.EvidenceSection
import org.shinokurosaki.psylog.core.domain.model.PharmacologyProfile
import org.shinokurosaki.psylog.core.domain.model.ToxicologyProfile
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository

class SqlDelightDrugCatalogRepository(
    private val database: DrugCatalogDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : DrugCatalogRepository {

    private val queries get() = database.drugCatalogQueries

    override suspend fun getById(id: EntityId): CatalogDrug? = withContext(dispatcher) {
        queries.selectDrugById(id.value).executeAsOneOrNull()?.let(::hydrateDrug)
    }

    override suspend fun getByCasNumber(casNumber: String): CatalogDrug? = withContext(dispatcher) {
        val normalized = casNumber.trim()
        if (normalized.isBlank()) return@withContext null
        queries.selectDrugByCasNumber(normalized).executeAsOneOrNull()?.let(::hydrateDrug)
    }

    override suspend fun getAll(): List<CatalogDrug> = withContext(dispatcher) {
        queries.selectAllDrugs().executeAsList().map(::hydrateDrug)
    }

    override suspend fun search(query: String): List<CatalogDrug> = withContext(dispatcher) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            queries.selectAllDrugs().executeAsList().map(::hydrateDrug)
        } else {
            queries.searchDrugs(trimmed).executeAsList().map(::hydrateDrug)
        }
    }

    override suspend fun upsert(drug: CatalogDrug): Unit = withContext(dispatcher) {
        database.transaction {
            upsertInTransaction(drug)
        }
    }

    override suspend fun upsertBatch(
        drugs: List<CatalogDrug>,
        sourceName: String,
        sourceVersion: String?
    ): CatalogImportBatch = withContext(dispatcher) {
        val now = RecordedTime.now()
        val batch = CatalogImportBatch(
            id = EntityId.random(),
            sourceName = sourceName.trim(),
            sourceVersion = sourceVersion?.trim()?.ifBlank { null },
            itemCount = drugs.size,
            importedAt = now
        )
        database.transactionWithResult {
            drugs.forEach(::upsertInTransaction)
            queries.insertImportBatch(
                id = batch.id.value,
                source_name = batch.sourceName,
                source_version = batch.sourceVersion,
                item_count = batch.itemCount.toLong(),
                imported_at_millis = batch.importedAt.epochMillis,
                imported_at_zone = batch.importedAt.zoneId
            )
            batch
        }
    }

    override suspend fun getImportBatches(): List<CatalogImportBatch> = withContext(dispatcher) {
        queries.selectAllImportBatches().executeAsList().map { row ->
            CatalogImportBatch(
                id = EntityId(row.id),
                sourceName = row.source_name,
                sourceVersion = row.source_version,
                itemCount = row.item_count.toInt(),
                importedAt = RecordedTime(row.imported_at_millis, row.imported_at_zone)
            )
        }
    }

    override suspend fun delete(id: EntityId): Unit = withContext(dispatcher) {
        queries.deleteDrug(id.value)
    }

    private fun upsertInTransaction(drug: CatalogDrug) {
        val normalizedCas = drug.casNumber?.trim()?.ifBlank { null }
        val existingById = queries.selectDrugById(drug.id.value).executeAsOneOrNull()
        val existingByCas = if (existingById == null && normalizedCas != null) {
            queries.selectDrugByCasNumber(normalizedCas).executeAsOneOrNull()
        } else {
            null
        }
        val targetId = existingById?.id ?: existingByCas?.id ?: drug.id.value
        val isUpdate = existingById != null || existingByCas != null

        val encodedDdi = DdiProfileStorageCodec.encode(drug.ddiProfile)
        if (isUpdate) {
            queries.updateDrug(
                generic_name = drug.genericName,
                display_name = drug.displayName,
                systematic_name = drug.systematicName,
                cas_number = normalizedCas,
                dosage_form = drug.dosageForm,
                pharmacology_markdown = drug.pharmacology.markdown,
                toxicology_markdown = drug.toxicology.markdown,
                effects_markdown = drug.effects.markdown,
                ddi_profile_json = encodedDdi,
                updated_at_millis = drug.updatedAt.epochMillis,
                updated_at_zone = drug.updatedAt.zoneId,
                id = targetId
            )
        } else {
            queries.insertDrug(
                id = targetId,
                generic_name = drug.genericName,
                display_name = drug.displayName,
                systematic_name = drug.systematicName,
                cas_number = normalizedCas,
                dosage_form = drug.dosageForm,
                pharmacology_markdown = drug.pharmacology.markdown,
                toxicology_markdown = drug.toxicology.markdown,
                effects_markdown = drug.effects.markdown,
                ddi_profile_json = encodedDdi,
                updated_at_millis = drug.updatedAt.epochMillis,
                updated_at_zone = drug.updatedAt.zoneId
            )
        }

        queries.deleteAliasesByDrug(targetId)
        drug.aliases
            .mapNotNull { item ->
                val trimmed = item.alias.trim()
                if (trimmed.isEmpty()) null else item.copy(alias = trimmed)
            }
            .distinctBy { it.alias to it.type }
            .forEach { alias ->
                queries.insertDrugAlias(
                    id = EntityId.random().value,
                    drug_id = targetId,
                    alias = alias.alias,
                    alias_type = alias.type.name,
                    language = alias.language
                )
            }

        queries.deleteActivityClassesByDrug(targetId)
        drug.activityClasses
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .forEach { activityClass ->
                queries.insertActivityClass(
                    drug_id = targetId,
                    activity_class = activityClass
                )
            }

        queries.deleteTargetsByDrug(targetId)
        drug.pharmacology.targets
            .filter { it.name.isNotBlank() }
            .forEach { target ->
                queries.insertDrugTarget(
                    id = EntityId.random().value,
                    drug_id = targetId,
                    target_name = target.name.trim(),
                    target_type = target.type,
                    action = target.action,
                    affinity = target.affinity
                )
            }

        queries.deleteEffectsByDrug(targetId)
        drug.effects.entries
            .filter { it.name.isNotBlank() }
            .forEach { effect ->
                queries.insertDrugEffect(
                    id = EntityId.random().value,
                    drug_id = targetId,
                    category = effect.category.name,
                    name = effect.name.trim(),
                    description = effect.description
                )
            }

        queries.deleteDrugEvidenceByDrug(targetId)
        drug.evidenceSources
            .distinctBy { it.id.value to it.section }
            .forEach { evidence ->
                val existingSource = queries.selectEvidenceSourceById(evidence.id.value).executeAsOneOrNull()
                if (existingSource != null) {
                    queries.updateEvidenceSource(
                        citation = evidence.citation,
                        url = evidence.url,
                        license = evidence.license,
                        id = evidence.id.value
                    )
                } else {
                    queries.insertEvidenceSource(
                        id = evidence.id.value,
                        citation = evidence.citation,
                        url = evidence.url,
                        license = evidence.license
                    )
                }
                queries.insertDrugEvidence(
                    drug_id = targetId,
                    evidence_source_id = evidence.id.value,
                    section = evidence.section.name
                )
            }
    }

    private fun hydrateDrug(row: Drug): CatalogDrug {
        val aliases = queries.selectAliasesByDrug(row.id).executeAsList().map { aliasRow ->
            DrugAlias(
                alias = aliasRow.alias,
                type = runCatching { AliasType.valueOf(aliasRow.alias_type) }.getOrDefault(AliasType.OTHER),
                language = aliasRow.language
            )
        }
        val activityClasses = queries.selectActivityClassesByDrug(row.id).executeAsList()
        val targets = queries.selectTargetsByDrug(row.id).executeAsList().map { targetRow ->
            DrugTarget(
                name = targetRow.target_name,
                type = targetRow.target_type,
                action = targetRow.action,
                affinity = targetRow.affinity
            )
        }
        val effectEntries = queries.selectEffectsByDrug(row.id).executeAsList().map { effectRow ->
            DrugEffectEntry(
                category = runCatching { EffectCategory.valueOf(effectRow.category) }
                    .getOrDefault(EffectCategory.OTHER),
                name = effectRow.name,
                description = effectRow.description
            )
        }
        val evidence = queries.selectEvidenceByDrug(row.id).executeAsList().map { evRow ->
            CatalogEvidenceRef(
                id = EntityId(evRow.id),
                section = runCatching { EvidenceSection.valueOf(evRow.section) }
                    .getOrDefault(EvidenceSection.GENERAL),
                citation = evRow.citation,
                url = evRow.url,
                license = evRow.license
            )
        }
        return CatalogDrug(
            id = EntityId(row.id),
            genericName = row.generic_name,
            displayName = row.display_name,
            systematicName = row.systematic_name,
            casNumber = row.cas_number,
            dosageForm = row.dosage_form,
            aliases = aliases,
            activityClasses = activityClasses,
            pharmacology = PharmacologyProfile(
                markdown = row.pharmacology_markdown,
                targets = targets
            ),
            toxicology = ToxicologyProfile(
                markdown = row.toxicology_markdown
            ),
            effects = EffectsProfile(
                markdown = row.effects_markdown,
                entries = effectEntries
            ),
            ddiProfile = DdiProfileStorageCodec.decode(row.ddi_profile_json),
            evidenceSources = evidence,
            updatedAt = RecordedTime(row.updated_at_millis, row.updated_at_zone)
        )
    }
}
