package org.shinokurosaki.psylog.integration.importexport

import org.shinokurosaki.psylog.core.common.DecimalAmount
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.DoseRecord
import org.shinokurosaki.psylog.core.domain.model.DoseRecordStatus
import org.shinokurosaki.psylog.core.domain.model.MedicationInstance
import org.shinokurosaki.psylog.core.domain.model.MedicationStatus
import org.shinokurosaki.psylog.core.domain.model.Quantity
import org.shinokurosaki.psylog.core.domain.repository.DoseRecordRepository
import org.shinokurosaki.psylog.core.domain.repository.MedicationRepository

data class DoseCsvImportReport(
    val importedCount: Int,
    val createdMedicationsCount: Int,
    val skippedDuplicates: Int,
    val errors: List<String>
)

/**
 * RFC-4180 compliant CSV exporter and importer for DoseRecord history.
 */
class DoseCsvExporterImporter(
    private val medicationRepository: MedicationRepository,
    private val doseRecordRepository: DoseRecordRepository
) {
    companion object {
        private val HEADERS = listOf(
            "id",
            "medication_id",
            "medication_name",
            "plan_id",
            "dose_value",
            "dose_unit",
            "route",
            "taken_at_millis",
            "taken_at_zone",
            "recorded_at_millis",
            "recorded_at_zone",
            "status",
            "notes"
        )
    }

    suspend fun exportCsv(): String {
        val medNames = medicationRepository.getAll().associate { it.id to it.displayName }
        val doses = doseRecordRepository.getAll()

        val sb = StringBuilder()
        sb.appendLine(HEADERS.joinToString(","))
        for (dose in doses) {
            val row = listOf(
                dose.id.value,
                dose.medicationInstanceId.value,
                medNames[dose.medicationInstanceId] ?: "",
                dose.planId?.value ?: "",
                dose.actualDose.value.raw,
                dose.actualDose.unit,
                dose.route.name,
                dose.takenAt.epochMillis.toString(),
                dose.takenAt.zoneId,
                dose.recordedAt.epochMillis.toString(),
                dose.recordedAt.zoneId,
                dose.status.name,
                dose.notes ?: ""
            )
            sb.appendLine(row.joinToString(",") { escapeCsv(it) })
        }
        return sb.toString()
    }

    suspend fun importCsv(csvContent: String): DoseCsvImportReport {
        val rows = parseCsv(csvContent)
        if (rows.size <= 1) {
            return DoseCsvImportReport(0, 0, 0, listOf("CSV has no data rows."))
        }

        val headerIndex = rows.first().mapIndexed { idx, col -> col.trim().lowercase() to idx }.toMap()
        val requiredCols = listOf("medication_id", "dose_value", "dose_unit", "taken_at_millis")
        val missing = requiredCols.filter { !headerIndex.containsKey(it) }
        if (missing.isNotEmpty()) {
            return DoseCsvImportReport(0, 0, 0, listOf("Missing required CSV columns: ${missing.joinToString(", ")}"))
        }

        val existingDoseIds = doseRecordRepository.getAll().map { it.id.value }.toMutableSet()
        val existingMedIds = medicationRepository.getAll().map { it.id.value }.toMutableSet()
        val now = RecordedTime.now()

        var imported = 0
        var createdMeds = 0
        var skipped = 0
        val errors = mutableListOf<String>()

        fun field(row: List<String>, col: String): String {
            val idx = headerIndex[col] ?: return ""
            return row.getOrNull(idx)?.trim().orEmpty()
        }

        for (r in 1 until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            val recordId = field(row, "id").ifEmpty { EntityId.random().value }
            if (existingDoseIds.contains(recordId)) {
                skipped++
                continue
            }

            val medId = field(row, "medication_id")
            val medName = field(row, "medication_name").ifEmpty { "Imported Medication" }
            val doseVal = field(row, "dose_value")
            val doseUnit = field(row, "dose_unit")
            val takenMillis = field(row, "taken_at_millis").toLongOrNull()

            if (medId.isEmpty() || doseVal.isEmpty() || doseUnit.isEmpty() || takenMillis == null) {
                errors += "Row $r: invalid medication_id, dose_value, dose_unit, or taken_at_millis."
                continue
            }

            runCatching {
                if (!existingMedIds.contains(medId)) {
                    medicationRepository.insert(
                        MedicationInstance(
                            id = EntityId(medId),
                            catalogDrugId = null,
                            displayName = medName,
                            ingredientSnapshot = null,
                            strengthSnapshot = null,
                            dosageForm = null,
                            createdAt = now,
                            status = MedicationStatus.ACTIVE
                        )
                    )
                    existingMedIds += medId
                    createdMeds++
                }

                val takenZone = field(row, "taken_at_zone").ifEmpty { now.zoneId }
                val recMillis = field(row, "recorded_at_millis").toLongOrNull() ?: now.epochMillis
                val recZone = field(row, "recorded_at_zone").ifEmpty { takenZone }
                val route = runCatching { AdministrationRoute.valueOf(field(row, "route").uppercase()) }
                    .getOrDefault(AdministrationRoute.ORAL)
                val status = runCatching { DoseRecordStatus.valueOf(field(row, "status").uppercase()) }
                    .getOrDefault(DoseRecordStatus.TAKEN)
                val planId = field(row, "plan_id").ifEmpty { null }?.let(::EntityId)
                val notes = field(row, "notes").ifEmpty { null }

                doseRecordRepository.insert(
                    DoseRecord(
                        id = EntityId(recordId),
                        medicationInstanceId = EntityId(medId),
                        planId = planId,
                        actualDose = Quantity(DecimalAmount(doseVal), doseUnit),
                        route = route,
                        takenAt = RecordedTime(takenMillis, takenZone),
                        recordedAt = RecordedTime(recMillis, recZone),
                        status = status,
                        notes = notes
                    )
                )
                existingDoseIds += recordId
                imported++
            }.onFailure { errors += "Row $r: ${it.message}" }
        }

        return DoseCsvImportReport(
            importedCount = imported,
            createdMedicationsCount = createdMeds,
            skippedDuplicates = skipped,
            errors = errors
        )
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private fun parseCsv(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow += cell.toString()
                        cell.clear()
                    }
                    '\r' -> {
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                        currentRow += cell.toString()
                        cell.clear()
                        rows += currentRow
                        currentRow = mutableListOf()
                    }
                    '\n' -> {
                        currentRow += cell.toString()
                        cell.clear()
                        rows += currentRow
                        currentRow = mutableListOf()
                    }
                    else -> cell.append(c)
                }
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += cell.toString()
            rows += currentRow
        }
        return rows
    }
}
