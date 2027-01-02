package org.shinokurosaki.psylog.integration.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.repository.DrugCatalogRepository
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository
import org.shinokurosaki.psylog.core.security.EncryptedBackupCipher
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogDrugDto
import org.shinokurosaki.psylog.integration.drugcatalog.CatalogImportPackage
import org.shinokurosaki.psylog.integration.drugcatalog.DrugAliasDto
import org.shinokurosaki.psylog.integration.drugcatalog.DrugCatalogJsonImporter
import org.shinokurosaki.psylog.integration.drugcatalog.DrugDdiProfileDto
import org.shinokurosaki.psylog.integration.drugcatalog.DrugEffectDto
import org.shinokurosaki.psylog.integration.drugcatalog.DrugEnzymeModifierDto
import org.shinokurosaki.psylog.integration.drugcatalog.DrugEnzymeSubstrateDto
import org.shinokurosaki.psylog.integration.drugcatalog.DrugTargetDto
import org.shinokurosaki.psylog.integration.drugcatalog.EffectsDto
import org.shinokurosaki.psylog.integration.drugcatalog.EvidenceSourceDto
import org.shinokurosaki.psylog.integration.drugcatalog.PharmacologyDto
import org.shinokurosaki.psylog.integration.drugcatalog.PkIivDto
import org.shinokurosaki.psylog.integration.drugcatalog.PkMetaboliteDto
import org.shinokurosaki.psylog.integration.drugcatalog.PkNcaDto
import org.shinokurosaki.psylog.integration.drugcatalog.PkNonlinearDto
import org.shinokurosaki.psylog.integration.drugcatalog.PkProfileDto
import org.shinokurosaki.psylog.integration.drugcatalog.ToxicologyDto
import org.shinokurosaki.psylog.integration.importexport.PersonalImportReport
import org.shinokurosaki.psylog.integration.importexport.PersonalJsonExporterImporter

@Serializable
data class BackupEnvelope(
    val formatVersion: Int = 1,
    val appName: String = "PsyLog",
    val createdAtEpochMillis: Long,
    val createdAtZoneId: String,
    val includeCatalog: Boolean,
    val payloadSha256: String,
    val personalDataJson: String,
    val catalogDataJson: String? = null
)

data class BackupCreationResult(
    val envelope: BackupEnvelope,
    val backupJson: String,
    val encrypted: Boolean = false,
)

data class BackupVerificationResult(
    val valid: Boolean,
    val expectedSha256: String?,
    val computedSha256: String?,
    val message: String,
    val envelope: BackupEnvelope? = null,
    val isEncrypted: Boolean = false,
    val requiresPassphrase: Boolean = false,
)

data class BackupRestoreResult(
    val verified: Boolean,
    val catalogImportedCount: Int,
    val personalImportReport: PersonalImportReport?,
    val errors: List<String>
)

class LocalBackupManager(
    private val personalTransfer: PersonalJsonExporterImporter,
    private val drugCatalogRepository: DrugCatalogRepository,
    private val pkProfileRepository: PkProfileRepository
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun createBackupSnapshot(
        includeCatalog: Boolean = true,
        passphrase: String? = null,
    ): BackupCreationResult {
        val now = RecordedTime.now()
        val personalJson = personalTransfer.exportJson()
        val catalogJson = if (includeCatalog) exportCatalogJson() else null
        val checksum = computeCanonicalChecksum(personalJson, catalogJson)

        val envelope = BackupEnvelope(
            formatVersion = 1,
            appName = "PsyLog",
            createdAtEpochMillis = now.epochMillis,
            createdAtZoneId = now.zoneId,
            includeCatalog = includeCatalog,
            payloadSha256 = checksum,
            personalDataJson = personalJson,
            catalogDataJson = catalogJson
        )
        val plainJson = json.encodeToString(BackupEnvelope.serializer(), envelope)
        val pass = passphrase?.takeIf { it.isNotEmpty() }
        val outputJson = if (pass != null) {
            EncryptedBackupCipher.encrypt(plainJson, pass)
        } else {
            plainJson
        }
        return BackupCreationResult(
            envelope = envelope,
            backupJson = outputJson,
            encrypted = pass != null,
        )
    }

    fun verifyBackupIntegrity(
        backupJson: String,
        passphrase: String? = null,
    ): BackupVerificationResult {
        val encrypted = EncryptedBackupCipher.isEncryptedBackup(backupJson)
        val effectiveJson = if (encrypted) {
            if (passphrase.isNullOrEmpty()) {
                return BackupVerificationResult(
                    valid = false,
                    expectedSha256 = null,
                    computedSha256 = null,
                    message = "该备份采用 AES-256-GCM 加密，请输入备份口令后再验签或恢复。",
                    isEncrypted = true,
                    requiresPassphrase = true,
                )
            }
            val decrypted = EncryptedBackupCipher.decrypt(backupJson, passphrase)
            decrypted.getOrElse { err ->
                return BackupVerificationResult(
                    valid = false,
                    expectedSha256 = null,
                    computedSha256 = null,
                    message = err.message ?: "解密失败",
                    isEncrypted = true,
                )
            }
        } else {
            backupJson
        }

        val envelope = runCatching {
            json.decodeFromString(BackupEnvelope.serializer(), effectiveJson)
        }.getOrElse { err ->
            return BackupVerificationResult(
                valid = false,
                expectedSha256 = null,
                computedSha256 = null,
                message = "Failed to parse backup JSON: ${err.message}",
                isEncrypted = encrypted,
            )
        }

        val computed = computeCanonicalChecksum(envelope.personalDataJson, envelope.catalogDataJson)
        val matches = computed.equals(envelope.payloadSha256, ignoreCase = true)
        return if (matches) {
            BackupVerificationResult(
                valid = true,
                expectedSha256 = envelope.payloadSha256,
                computedSha256 = computed,
                message = if (encrypted) "AES-256-GCM 解密成功，SHA-256 校验通过。" else "SHA-256 checksum verified.",
                envelope = envelope,
                isEncrypted = encrypted,
            )
        } else {
            BackupVerificationResult(
                valid = false,
                expectedSha256 = envelope.payloadSha256,
                computedSha256 = computed,
                message = "Checksum mismatch: backup file may be corrupted or tampered with.",
                isEncrypted = encrypted,
            )
        }
    }

    suspend fun restoreBackupSnapshot(
        backupJson: String,
        passphrase: String? = null,
    ): BackupRestoreResult {
        val verification = verifyBackupIntegrity(backupJson, passphrase)
        val envelope = verification.envelope
        if (!verification.valid || envelope == null) {
            return BackupRestoreResult(
                verified = false,
                catalogImportedCount = 0,
                personalImportReport = null,
                errors = listOf(verification.message)
            )
        }

        val errors = mutableListOf<String>()
        var catalogCount = 0

        if (envelope.includeCatalog && !envelope.catalogDataJson.isNullOrBlank()) {
            val catalogImporter = DrugCatalogJsonImporter(drugCatalogRepository, pkProfileRepository)
            val catalogReport = catalogImporter.importJson(envelope.catalogDataJson)
            catalogCount = catalogReport.importedCount
            if (catalogReport.errors.isNotEmpty() && catalogReport.importedCount == 0 &&
                !catalogReport.errors.all { it.contains("no items", ignoreCase = true) }
            ) {
                errors += catalogReport.errors
            }
        }

        val personalReport = personalTransfer.importJson(envelope.personalDataJson)
        errors += personalReport.errors

        return BackupRestoreResult(
            verified = true,
            catalogImportedCount = catalogCount,
            personalImportReport = personalReport,
            errors = errors
        )
    }

    private suspend fun exportCatalogJson(): String {
        val drugs = drugCatalogRepository.getAll()
        val items = drugs.map { drug ->
            val profiles = pkProfileRepository.getCatalogProfiles(drug.id)
            CatalogDrugDto(
                id = drug.id.value,
                displayName = drug.displayName,
                genericName = drug.genericName,
                systematicName = drug.systematicName,
                casNumber = drug.casNumber,
                dosageForm = drug.dosageForm,
                aliases = drug.aliases.map { DrugAliasDto(it.alias, it.type.name, it.language) },
                activityClasses = drug.activityClasses,
                pharmacology = PharmacologyDto(
                    markdown = drug.pharmacology.markdown,
                    targets = drug.pharmacology.targets.map {
                        DrugTargetDto(it.name, it.type, it.action, it.affinity)
                    }
                ),
                toxicology = ToxicologyDto(markdown = drug.toxicology.markdown),
                effects = EffectsDto(
                    markdown = drug.effects.markdown,
                    entries = drug.effects.entries.map {
                        DrugEffectDto(it.category.name, it.name, it.description)
                    }
                ),
                ddiProfile = drug.ddiProfile?.takeIf { !it.isEmpty() }?.let { ddi ->
                    DrugDdiProfileDto(
                        substrates = ddi.substrates.map {
                            DrugEnzymeSubstrateDto(it.enzyme, it.fm, it.role.name, it.isProdrugActivation)
                        },
                        modifiers = ddi.modifiers.map {
                            DrugEnzymeModifierDto(it.enzyme, it.action.name, it.kiMgPerLiter, it.foldEffect)
                        },
                        pdRiskTags = ddi.pdRiskTags.map { it.name },
                        evidenceSourceId = ddi.evidenceSourceId?.value,
                        notes = ddi.notes
                    )
                },
                evidenceSources = drug.evidenceSources.map {
                    EvidenceSourceDto(it.id.value, it.section.name, it.citation, it.url, it.license)
                },
                pkProfiles = profiles.map { p ->
                    PkProfileDto(
                        id = p.id.value,
                        route = p.route.name,
                        formulation = p.formulation,
                        v1Liters = p.compartment.v1Liters,
                        clLitersPerHour = p.compartment.clLitersPerHour,
                        v2Liters = p.compartment.v2Liters,
                        q2LitersPerHour = p.compartment.q2LitersPerHour,
                        v3Liters = p.compartment.v3Liters,
                        q3LitersPerHour = p.compartment.q3LitersPerHour,
                        isApparentOverF = p.compartment.isApparentOverF,
                        absorptionModel = p.absorption.model.name,
                        kaPerHour = p.absorption.kaPerHour,
                        bioavailabilityF = p.absorption.bioavailabilityF,
                        lagTimeHours = p.absorption.lagTimeHours,
                        infusionDurationHours = p.absorption.infusionDurationHours,
                        transitCount = p.absorption.transitCount,
                        transitRatePerHour = p.absorption.transitRatePerHour,
                        metabolite = p.metabolite?.let {
                            PkMetaboliteDto(it.name, it.kMetPerHour, it.vmLiters, it.clmLitersPerHour)
                        },
                        nonlinear = p.nonlinear?.let {
                            PkNonlinearDto(it.vmaxMgPerHour, it.kmMgPerLiter)
                        },
                        nca = PkNcaDto(
                            halfLifeHours = p.nca.halfLifeHours,
                            tmaxHours = p.nca.tmaxHours,
                            referenceDoseMg = p.nca.referenceDoseMg,
                            referenceCmax = p.nca.referenceCmax,
                            referenceAucInf = p.nca.referenceAucInf,
                            concentrationUnit = p.nca.concentrationUnit
                        ),
                        iiv = p.iiv?.let {
                            PkIivDto(it.clCvPercent, it.v1CvPercent, it.kaCvPercent, it.q2CvPercent, it.v2CvPercent)
                        },
                        referenceWeightKg = p.referenceWeightKg,
                        evidenceSourceId = p.evidenceSourceId?.value,
                        notes = p.notes
                    )
                }
            )
        }
        val pkg = CatalogImportPackage(
            sourceName = "psylog-backup",
            sourceVersion = "1",
            items = items
        )
        return json.encodeToString(CatalogImportPackage.serializer(), pkg)
    }

    private fun computeCanonicalChecksum(personalJson: String, catalogJson: String?): String {
        return Sha256.hex("PERSONAL::$personalJson::CATALOG::${catalogJson.orEmpty()}")
    }
}
