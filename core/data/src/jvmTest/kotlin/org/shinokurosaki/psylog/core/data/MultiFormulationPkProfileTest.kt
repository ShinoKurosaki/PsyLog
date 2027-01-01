package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class MultiFormulationPkProfileTest {

    @Test
    fun sameDrugSameRouteDistinctFormulationsCoexistAndResolveIndependently(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val now = RecordedTime.now()

        val drugId = EntityId.random()
        container.drugCatalogRepository.upsert(
            CatalogDrug(
                id = drugId,
                genericName = "multi-tablet-example",
                displayName = "示例药物",
                casNumber = "999-99-9",
                dosageForm = "速释片 / 缓释片",
                updatedAt = now,
            )
        )

        // Two distinct ORAL formulations on the SAME catalog drug
        container.pkProfileRepository.upsertCatalogProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.CATALOG_BUNDLED,
                catalogDrugId = drugId,
                route = AdministrationRoute.ORAL,
                formulation = "速释片",
                nca = PkNcaParams(halfLifeHours = 6.0, tmaxHours = 1.5),
                updatedAt = now,
            )
        )
        container.pkProfileRepository.upsertCatalogProfile(
            PkParameterProfile(
                id = EntityId.random(),
                source = PkParameterSource.CATALOG_BUNDLED,
                catalogDrugId = drugId,
                route = AdministrationRoute.ORAL,
                formulation = "缓释片",
                nca = PkNcaParams(halfLifeHours = 14.0, tmaxHours = 6.0),
                updatedAt = now,
            )
        )

        val storedCatalogProfiles = container.pkProfileRepository.getCatalogProfiles(drugId)
        assertEquals(2, storedCatalogProfiles.size, "IR and ER oral profiles must not overwrite each other")

        val irMed = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = drugId,
            displayName = "示例药物（速释片）",
            ingredientSnapshot = "multi-tablet-example",
            strengthSnapshot = null,
            dosageForm = "速释片",
            createdAt = now,
            status = MedicationStatus.ACTIVE,
        )
        val erMed = MedicationInstance(
            id = EntityId.random(),
            catalogDrugId = drugId,
            displayName = "示例药物（缓释片）",
            ingredientSnapshot = "multi-tablet-example",
            strengthSnapshot = null,
            dosageForm = "缓释片",
            createdAt = now,
            status = MedicationStatus.ACTIVE,
        )
        container.medicationRepository.insert(irMed)
        container.medicationRepository.insert(erMed)

        val resolvedIr = container.pkProfileRepository.resolveEffectiveProfile(
            medicationInstanceId = irMed.id,
            catalogDrugId = drugId,
            route = AdministrationRoute.ORAL,
            formulation = irMed.dosageForm,
        )
        val resolvedEr = container.pkProfileRepository.resolveEffectiveProfile(
            medicationInstanceId = erMed.id,
            catalogDrugId = drugId,
            route = AdministrationRoute.ORAL,
            formulation = erMed.dosageForm,
        )

        assertNotNull(resolvedIr)
        assertNotNull(resolvedEr)
        assertEquals("速释片", resolvedIr.formulation)
        assertEquals(1.5, resolvedIr.nca.tmaxHours)
        assertEquals("缓释片", resolvedEr.formulation)
        assertEquals(6.0, resolvedEr.nca.tmaxHours)
    }
}
