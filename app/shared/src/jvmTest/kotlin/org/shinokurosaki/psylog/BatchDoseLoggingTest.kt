package org.shinokurosaki.psylog

import kotlinx.coroutines.runBlocking
import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.data.PsyLogDataContainer
import org.shinokurosaki.psylog.core.database.JvmDatabaseDriverFactory
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.CatalogDrug
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.ui.BatchDoseTarget
import org.shinokurosaki.psylog.ui.expandBatchDoseDrafts
import org.shinokurosaki.psylog.ui.persistBatchDoseDrafts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BatchDoseLoggingTest {

    @Test
    fun expandsRepeatBackfillAndDeduplicatesCatalogMedicationInstances(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val anchor = RecordedTime(epochMillis = 1_800_000_000_000L, zoneId = "UTC")

        val catalogDrug = CatalogDrug(
            id = EntityId.random(),
            genericName = "venlafaxine",
            displayName = "文拉法辛",
            casNumber = "93413-69-5",
            dosageForm = "缓释片 / 速释片",
            updatedAt = anchor,
        )
        container.drugCatalogRepository.upsert(catalogDrug)

        // 1. Expand 3 backwards daily doses of XR + 2 doses of IR in one batch
        val xrDrafts = expandBatchDoseDrafts(
            target = BatchDoseTarget.Catalog(catalogDrug, "缓释片"),
            displayTitle = "文拉法辛（缓释片）",
            amount = DecimalAmount("75"),
            unit = "mg",
            route = AdministrationRoute.ORAL,
            anchorTakenAt = anchor,
            status = DoseRecordStatus.TAKEN,
            notes = "早饭后",
            repeatCount = 3,
            intervalHours = 24,
            backwards = true,
        )
        assertEquals(3, xrDrafts.size)
        assertEquals(anchor.epochMillis - 48 * 3_600_000L, xrDrafts[0].takenAt.epochMillis)
        assertEquals(anchor.epochMillis - 24 * 3_600_000L, xrDrafts[1].takenAt.epochMillis)
        assertEquals(anchor.epochMillis, xrDrafts[2].takenAt.epochMillis)

        val irDrafts = expandBatchDoseDrafts(
            target = BatchDoseTarget.Catalog(catalogDrug, "速释片"),
            displayTitle = "文拉法辛（速释片）",
            amount = DecimalAmount("37.5"),
            unit = "mg",
            route = AdministrationRoute.ORAL,
            anchorTakenAt = anchor,
            status = DoseRecordStatus.TAKEN,
            notes = "",
            repeatCount = 2,
            intervalHours = 12,
            backwards = false,
        )
        assertEquals(2, irDrafts.size)
        assertEquals(anchor.epochMillis + 12 * 3_600_000L, irDrafts[1].takenAt.epochMillis)

        // 2. Persist all 5 drafts together
        val result = persistBatchDoseDrafts(container, xrDrafts + irDrafts)
        assertTrue(result.isSuccess)
        assertEquals(5, result.getOrThrow())

        // Must create exactly 2 MedicationInstances (one for 缓释片, one for 速释片) and 5 DoseRecords
        val meds = container.medicationRepository.getAll()
        assertEquals(2, meds.size, "Same catalog drug + formulation must reuse one MedicationInstance across batch")
        val doses = container.doseRecordRepository.getAll()
        assertEquals(5, doses.size)

        val xrMed = meds.first { it.dosageForm == "缓释片" }
        val irMed = meds.first { it.dosageForm == "速释片" }
        assertEquals(3, container.doseRecordRepository.getByMedication(xrMed.id).size)
        assertEquals(2, container.doseRecordRepository.getByMedication(irMed.id).size)
    }

    @Test
    fun rejectsBatchAtomicallyWhenAnyAmountIsInvalid(): Unit = runBlocking {
        val container = PsyLogDataContainer(JvmDatabaseDriverFactory.inMemory())
        val anchor = RecordedTime.now()
        val drug = CatalogDrug(EntityId.random(), "test", "测试药", updatedAt = anchor)
        val valid = expandBatchDoseDrafts(
            target = BatchDoseTarget.Catalog(drug, null),
            displayTitle = "测试药",
            amount = DecimalAmount("10"),
            unit = "mg",
            route = AdministrationRoute.ORAL,
            anchorTakenAt = anchor,
            status = DoseRecordStatus.TAKEN,
            notes = "",
            repeatCount = 1,
            intervalHours = 24,
            backwards = true,
        )
        val invalid = valid.first().copy(localKey = "bad", amountRaw = "abc")
        val res = persistBatchDoseDrafts(container, valid + invalid)
        assertTrue(res.isFailure)
        assertTrue(container.doseRecordRepository.getAll().isEmpty(), "Failed validation must not partially write doses")
    }
}
