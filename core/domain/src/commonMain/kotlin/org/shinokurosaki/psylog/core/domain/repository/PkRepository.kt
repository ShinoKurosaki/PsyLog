package org.shinokurosaki.psylog.core.domain.repository

import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.PkObservation
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile

interface PkProfileRepository {
    suspend fun getCatalogProfiles(catalogDrugId: EntityId): List<PkParameterProfile>
    suspend fun countCatalogProfiles(): Long
    suspend fun upsertCatalogProfile(profile: PkParameterProfile)
    suspend fun deleteCatalogProfile(id: EntityId)

    suspend fun getUserProfiles(medicationInstanceId: EntityId): List<PkParameterProfile>
    suspend fun upsertUserProfile(profile: PkParameterProfile)
    suspend fun deleteUserProfile(id: EntityId)

    /**
     * Resolves the effective PK profile for a medication + route (+ optional formulation):
     * user custom parameters in personal.sqlite override pre-release catalog parameters in drug_catalog.sqlite.
     * When [formulation] is provided, an exact (case-insensitive) formulation match is preferred before
     * falling back to a route-only match.
     */
    suspend fun resolveEffectiveProfile(
        medicationInstanceId: EntityId,
        catalogDrugId: EntityId?,
        route: AdministrationRoute,
        formulation: String? = null,
    ): PkParameterProfile?
}

interface PkObservationRepository {
    suspend fun getAll(): List<PkObservation>
    suspend fun getByMedication(medicationId: EntityId): List<PkObservation>
    suspend fun insert(observation: PkObservation)
    suspend fun delete(id: EntityId)
}
