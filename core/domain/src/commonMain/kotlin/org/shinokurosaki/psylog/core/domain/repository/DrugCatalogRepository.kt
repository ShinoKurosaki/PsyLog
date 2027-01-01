package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.CatalogImportBatch

interface DrugCatalogRepository {
    suspend fun getById(id: EntityId): CatalogDrug?
    suspend fun getByCasNumber(casNumber: String): CatalogDrug?
    suspend fun getAll(): List<CatalogDrug>
    suspend fun search(query: String): List<CatalogDrug>
    suspend fun upsert(drug: CatalogDrug)
    suspend fun upsertBatch(
        drugs: List<CatalogDrug>,
        sourceName: String,
        sourceVersion: String? = null
    ): CatalogImportBatch
    suspend fun getImportBatches(): List<CatalogImportBatch>
    suspend fun delete(id: EntityId)
}
