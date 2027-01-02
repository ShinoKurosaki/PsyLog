package org.shinokurosaki.psylog.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.database.catalog.DrugCatalogDatabase
import org.shinokurosaki.psylog.core.database.catalog.Drug_pk_profile
import org.shinokurosaki.psylog.core.database.personal.PersonalDatabase
import org.shinokurosaki.psylog.core.database.personal.User_pk_profile
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkMetaboliteParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkNonlinearParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.core.domain.repository.PkProfileRepository

class SqlDelightPkProfileRepository(
    private val personalDatabase: PersonalDatabase,
    private val catalogDatabase: DrugCatalogDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : PkProfileRepository {

    private val personalQueries get() = personalDatabase.personalQueries
    private val catalogQueries get() = catalogDatabase.drugCatalogQueries

    override suspend fun getCatalogProfiles(catalogDrugId: EntityId): List<PkParameterProfile> =
        withContext(dispatcher) {
            catalogQueries.selectPkProfilesByDrug(catalogDrugId.value).executeAsList().map { it.toDomain() }
        }

    override suspend fun countCatalogProfiles(): Long = withContext(dispatcher) {
        catalogQueries.countAllDrugPkProfiles().executeAsOne()
    }

    override suspend fun upsertCatalogProfile(profile: PkParameterProfile): Unit = withContext(dispatcher) {
        val drugId = requireNotNull(profile.catalogDrugId) {
            "catalogDrugId is required when saving a catalog PK profile"
        }
        catalogDatabase.transaction {
            val existingById = catalogQueries.selectPkProfileById(profile.id.value).executeAsOneOrNull()
            val normalizedForm = normalizeFormulation(profile.formulation)
            val existingByRouteAndForm = existingById ?: catalogQueries
                .selectPkProfilesByDrug(drugId.value)
                .executeAsList()
                .firstOrNull { row ->
                    row.route == profile.route.name && normalizeFormulation(row.formulation) == normalizedForm
                }
            val targetId = existingByRouteAndForm?.id ?: profile.id.value
            val isUpdate = existingByRouteAndForm != null
            val apparentFlag = if (profile.compartment.isApparentOverF) 1L else 0L

            if (isUpdate) {
                catalogQueries.updateDrugPkProfile(
                    route = profile.route.name,
                    formulation = profile.formulation,
                    v1_liters = profile.compartment.v1Liters,
                    cl_l_per_h = profile.compartment.clLitersPerHour,
                    v2_liters = profile.compartment.v2Liters,
                    q2_l_per_h = profile.compartment.q2LitersPerHour,
                    v3_liters = profile.compartment.v3Liters,
                    q3_l_per_h = profile.compartment.q3LitersPerHour,
                    is_apparent_over_f = apparentFlag,
                    absorption_model = profile.absorption.model.name,
                    ka_per_h = profile.absorption.kaPerHour,
                    bioavailability_f = profile.absorption.bioavailabilityF,
                    lag_time_h = profile.absorption.lagTimeHours,
                    infusion_duration_h = profile.absorption.infusionDurationHours,
                    transit_count = profile.absorption.transitCount?.toLong(),
                    transit_rate_per_h = profile.absorption.transitRatePerHour,
                    metabolite_name = profile.metabolite?.name,
                    k_met_per_h = profile.metabolite?.kMetPerHour,
                    vm_liters = profile.metabolite?.vmLiters,
                    clm_l_per_h = profile.metabolite?.clmLitersPerHour,
                    vmax_mg_per_h = profile.nonlinear?.vmaxMgPerHour,
                    km_mg_per_l = profile.nonlinear?.kmMgPerLiter,
                    half_life_h = profile.nca.halfLifeHours,
                    tmax_h = profile.nca.tmaxHours,
                    ref_dose_mg = profile.nca.referenceDoseMg,
                    ref_cmax = profile.nca.referenceCmax,
                    ref_auc_inf = profile.nca.referenceAucInf,
                    concentration_unit = profile.nca.concentrationUnit,
                    cl_cv_pct = profile.iiv?.clCvPercent,
                    v1_cv_pct = profile.iiv?.v1CvPercent,
                    ka_cv_pct = profile.iiv?.kaCvPercent,
                    q2_cv_pct = profile.iiv?.q2CvPercent,
                    v2_cv_pct = profile.iiv?.v2CvPercent,
                    reference_weight_kg = profile.referenceWeightKg,
                    evidence_source_id = profile.evidenceSourceId?.value,
                    notes = profile.notes,
                    updated_at_millis = profile.updatedAt.epochMillis,
                    updated_at_zone = profile.updatedAt.zoneId,
                    id = targetId
                )
            } else {
                catalogQueries.insertDrugPkProfile(
                    id = targetId,
                    drug_id = drugId.value,
                    route = profile.route.name,
                    formulation = profile.formulation,
                    v1_liters = profile.compartment.v1Liters,
                    cl_l_per_h = profile.compartment.clLitersPerHour,
                    v2_liters = profile.compartment.v2Liters,
                    q2_l_per_h = profile.compartment.q2LitersPerHour,
                    v3_liters = profile.compartment.v3Liters,
                    q3_l_per_h = profile.compartment.q3LitersPerHour,
                    is_apparent_over_f = apparentFlag,
                    absorption_model = profile.absorption.model.name,
                    ka_per_h = profile.absorption.kaPerHour,
                    bioavailability_f = profile.absorption.bioavailabilityF,
                    lag_time_h = profile.absorption.lagTimeHours,
                    infusion_duration_h = profile.absorption.infusionDurationHours,
                    transit_count = profile.absorption.transitCount?.toLong(),
                    transit_rate_per_h = profile.absorption.transitRatePerHour,
                    metabolite_name = profile.metabolite?.name,
                    k_met_per_h = profile.metabolite?.kMetPerHour,
                    vm_liters = profile.metabolite?.vmLiters,
                    clm_l_per_h = profile.metabolite?.clmLitersPerHour,
                    vmax_mg_per_h = profile.nonlinear?.vmaxMgPerHour,
                    km_mg_per_l = profile.nonlinear?.kmMgPerLiter,
                    half_life_h = profile.nca.halfLifeHours,
                    tmax_h = profile.nca.tmaxHours,
                    ref_dose_mg = profile.nca.referenceDoseMg,
                    ref_cmax = profile.nca.referenceCmax,
                    ref_auc_inf = profile.nca.referenceAucInf,
                    concentration_unit = profile.nca.concentrationUnit,
                    cl_cv_pct = profile.iiv?.clCvPercent,
                    v1_cv_pct = profile.iiv?.v1CvPercent,
                    ka_cv_pct = profile.iiv?.kaCvPercent,
                    q2_cv_pct = profile.iiv?.q2CvPercent,
                    v2_cv_pct = profile.iiv?.v2CvPercent,
                    reference_weight_kg = profile.referenceWeightKg,
                    evidence_source_id = profile.evidenceSourceId?.value,
                    notes = profile.notes,
                    updated_at_millis = profile.updatedAt.epochMillis,
                    updated_at_zone = profile.updatedAt.zoneId
                )
            }
        }
    }

    override suspend fun deleteCatalogProfile(id: EntityId): Unit = withContext(dispatcher) {
        catalogQueries.deleteDrugPkProfile(id.value)
    }

    override suspend fun getUserProfiles(medicationInstanceId: EntityId): List<PkParameterProfile> =
        withContext(dispatcher) {
            personalQueries.selectUserPkProfilesByMedication(medicationInstanceId.value)
                .executeAsList()
                .map { it.toDomain() }
        }

    override suspend fun upsertUserProfile(profile: PkParameterProfile): Unit = withContext(dispatcher) {
        val medId = requireNotNull(profile.medicationInstanceId) {
            "medicationInstanceId is required when saving a user PK profile"
        }
        personalDatabase.transaction {
            val existingById = personalQueries.selectUserPkProfileById(profile.id.value).executeAsOneOrNull()
            val normalizedForm = normalizeFormulation(profile.formulation)
            val existingByRouteAndForm = existingById ?: personalQueries
                .selectUserPkProfilesByMedication(medId.value)
                .executeAsList()
                .firstOrNull { row ->
                    row.route == profile.route.name && normalizeFormulation(row.formulation) == normalizedForm
                }
            val targetId = existingByRouteAndForm?.id ?: profile.id.value
            val isUpdate = existingByRouteAndForm != null
            val apparentFlag = if (profile.compartment.isApparentOverF) 1L else 0L

            if (isUpdate) {
                personalQueries.updateUserPkProfile(
                    route = profile.route.name,
                    formulation = profile.formulation,
                    v1_liters = profile.compartment.v1Liters,
                    cl_l_per_h = profile.compartment.clLitersPerHour,
                    v2_liters = profile.compartment.v2Liters,
                    q2_l_per_h = profile.compartment.q2LitersPerHour,
                    v3_liters = profile.compartment.v3Liters,
                    q3_l_per_h = profile.compartment.q3LitersPerHour,
                    is_apparent_over_f = apparentFlag,
                    absorption_model = profile.absorption.model.name,
                    ka_per_h = profile.absorption.kaPerHour,
                    bioavailability_f = profile.absorption.bioavailabilityF,
                    lag_time_h = profile.absorption.lagTimeHours,
                    infusion_duration_h = profile.absorption.infusionDurationHours,
                    transit_count = profile.absorption.transitCount?.toLong(),
                    transit_rate_per_h = profile.absorption.transitRatePerHour,
                    metabolite_name = profile.metabolite?.name,
                    k_met_per_h = profile.metabolite?.kMetPerHour,
                    vm_liters = profile.metabolite?.vmLiters,
                    clm_l_per_h = profile.metabolite?.clmLitersPerHour,
                    vmax_mg_per_h = profile.nonlinear?.vmaxMgPerHour,
                    km_mg_per_l = profile.nonlinear?.kmMgPerLiter,
                    half_life_h = profile.nca.halfLifeHours,
                    tmax_h = profile.nca.tmaxHours,
                    ref_dose_mg = profile.nca.referenceDoseMg,
                    ref_cmax = profile.nca.referenceCmax,
                    ref_auc_inf = profile.nca.referenceAucInf,
                    concentration_unit = profile.nca.concentrationUnit,
                    cl_cv_pct = profile.iiv?.clCvPercent,
                    v1_cv_pct = profile.iiv?.v1CvPercent,
                    ka_cv_pct = profile.iiv?.kaCvPercent,
                    q2_cv_pct = profile.iiv?.q2CvPercent,
                    v2_cv_pct = profile.iiv?.v2CvPercent,
                    reference_weight_kg = profile.referenceWeightKg,
                    evidence_source_id = profile.evidenceSourceId?.value,
                    notes = profile.notes,
                    updated_at_millis = profile.updatedAt.epochMillis,
                    updated_at_zone = profile.updatedAt.zoneId,
                    id = targetId
                )
            } else {
                personalQueries.insertUserPkProfile(
                    id = targetId,
                    medication_instance_id = medId.value,
                    route = profile.route.name,
                    formulation = profile.formulation,
                    v1_liters = profile.compartment.v1Liters,
                    cl_l_per_h = profile.compartment.clLitersPerHour,
                    v2_liters = profile.compartment.v2Liters,
                    q2_l_per_h = profile.compartment.q2LitersPerHour,
                    v3_liters = profile.compartment.v3Liters,
                    q3_l_per_h = profile.compartment.q3LitersPerHour,
                    is_apparent_over_f = apparentFlag,
                    absorption_model = profile.absorption.model.name,
                    ka_per_h = profile.absorption.kaPerHour,
                    bioavailability_f = profile.absorption.bioavailabilityF,
                    lag_time_h = profile.absorption.lagTimeHours,
                    infusion_duration_h = profile.absorption.infusionDurationHours,
                    transit_count = profile.absorption.transitCount?.toLong(),
                    transit_rate_per_h = profile.absorption.transitRatePerHour,
                    metabolite_name = profile.metabolite?.name,
                    k_met_per_h = profile.metabolite?.kMetPerHour,
                    vm_liters = profile.metabolite?.vmLiters,
                    clm_l_per_h = profile.metabolite?.clmLitersPerHour,
                    vmax_mg_per_h = profile.nonlinear?.vmaxMgPerHour,
                    km_mg_per_l = profile.nonlinear?.kmMgPerLiter,
                    half_life_h = profile.nca.halfLifeHours,
                    tmax_h = profile.nca.tmaxHours,
                    ref_dose_mg = profile.nca.referenceDoseMg,
                    ref_cmax = profile.nca.referenceCmax,
                    ref_auc_inf = profile.nca.referenceAucInf,
                    concentration_unit = profile.nca.concentrationUnit,
                    cl_cv_pct = profile.iiv?.clCvPercent,
                    v1_cv_pct = profile.iiv?.v1CvPercent,
                    ka_cv_pct = profile.iiv?.kaCvPercent,
                    q2_cv_pct = profile.iiv?.q2CvPercent,
                    v2_cv_pct = profile.iiv?.v2CvPercent,
                    reference_weight_kg = profile.referenceWeightKg,
                    evidence_source_id = profile.evidenceSourceId?.value,
                    notes = profile.notes,
                    updated_at_millis = profile.updatedAt.epochMillis,
                    updated_at_zone = profile.updatedAt.zoneId
                )
            }
            personalQueries.insertAuditEvent(
                id = EntityId.random().value,
                entity_type = "USER_PK_PROFILE",
                entity_id = targetId,
                action = if (isUpdate) "UPDATED" else "CREATED",
                payload = "medicationId=${medId.value},route=${profile.route.name}",
                created_at_millis = profile.updatedAt.epochMillis,
                created_at_zone = profile.updatedAt.zoneId
            )
        }
    }

    override suspend fun deleteUserProfile(id: EntityId): Unit = withContext(dispatcher) {
        personalQueries.deleteUserPkProfile(id.value)
    }

    override suspend fun resolveEffectiveProfile(
        medicationInstanceId: EntityId,
        catalogDrugId: EntityId?,
        route: AdministrationRoute,
        formulation: String?,
    ): PkParameterProfile? = withContext(dispatcher) {
        val targetForm = normalizeFormulation(formulation)

        val userProfiles = personalQueries
            .selectUserPkProfilesByMedication(medicationInstanceId.value)
            .executeAsList()
            .filter { it.route == route.name }
        if (userProfiles.isNotEmpty()) {
            val matchedUser = pickBestFormulationMatch(
                candidates = userProfiles,
                targetForm = targetForm,
                formulationOf = { it.formulation },
            )
            return@withContext matchedUser.toDomain()
        }

        if (catalogDrugId != null) {
            val catalogProfiles = catalogQueries
                .selectPkProfilesByDrug(catalogDrugId.value)
                .executeAsList()
                .filter { it.route == route.name }
            if (catalogProfiles.isNotEmpty()) {
                val matchedCatalog = pickBestFormulationMatch(
                    candidates = catalogProfiles,
                    targetForm = targetForm,
                    formulationOf = { it.formulation },
                )
                return@withContext matchedCatalog.toDomain()
            }
        }
        null
    }

    private fun <T> pickBestFormulationMatch(
        candidates: List<T>,
        targetForm: String?,
        formulationOf: (T) -> String?,
    ): T {
        if (candidates.size == 1 || targetForm == null) return candidates.first()

        // 1. Exact normalized match
        candidates.firstOrNull { normalizeFormulation(formulationOf(it)) == targetForm }?.let { return it }

        // 2. Substring containment match
        candidates.firstOrNull { c ->
            val f = normalizeFormulation(formulationOf(c)) ?: return@firstOrNull false
            f.contains(targetForm) || targetForm.contains(f)
        }?.let { return it }

        // 3. Pharmacokinetic release-class keyword match (XL/24h vs SR/12h vs ER/XR vs IR vs LAI)
        val targetClass = classifyReleaseType(targetForm)
        if (targetClass != null) {
            candidates.firstOrNull { c ->
                val f = normalizeFormulation(formulationOf(c)) ?: return@firstOrNull false
                classifyReleaseType(f) == targetClass
            }?.let { return it }
        }

        // 4. Generic (null formulation) fallback, then first candidate
        return candidates.firstOrNull { normalizeFormulation(formulationOf(it)) == null } ?: candidates.first()
    }

    private fun classifyReleaseType(normalized: String): String? = when {
        normalized.contains("xl") || normalized.contains("24") || normalized.contains("控释") -> "XL"
        normalized.contains("sr") || normalized.contains("12") -> "SR"
        normalized.contains("lai") || normalized.contains("油剂") || normalized.contains("长效") -> "LAI"
        normalized.contains("鼻") || normalized.contains("nasal") -> "NASAL"
        normalized.contains("xr") || normalized.contains("er") || normalized.contains("cr") || normalized.contains("缓释") -> "ER"
        normalized.contains("dr") || normalized.contains("肠溶") -> "DR"
        normalized.contains("ir") || normalized.contains("速释") || normalized.contains("普通") || normalized.contains("口崩") -> "IR"
        else -> null
    }

    private fun normalizeFormulation(raw: String?): String? =
        raw?.trim()?.lowercase()?.ifEmpty { null }

    private fun Drug_pk_profile.toDomain(): PkParameterProfile = buildProfile(
        id = id,
        source = PkParameterSource.CATALOG_BUNDLED,
        catalogDrugId = drug_id,
        medicationInstanceId = null,
        route = route,
        formulation = formulation,
        v1 = v1_liters,
        cl = cl_l_per_h,
        v2 = v2_liters,
        q2 = q2_l_per_h,
        v3 = v3_liters,
        q3 = q3_l_per_h,
        isApparentOverF = is_apparent_over_f != 0L,
        absorptionModel = absorption_model,
        ka = ka_per_h,
        bioF = bioavailability_f,
        lag = lag_time_h,
        infusion = infusion_duration_h,
        transitCount = transit_count,
        transitRate = transit_rate_per_h,
        metName = metabolite_name,
        kMet = k_met_per_h,
        vm = vm_liters,
        clm = clm_l_per_h,
        vmax = vmax_mg_per_h,
        km = km_mg_per_l,
        halfLife = half_life_h,
        tmax = tmax_h,
        refDose = ref_dose_mg,
        refCmax = ref_cmax,
        refAuc = ref_auc_inf,
        concUnit = concentration_unit,
        clCv = cl_cv_pct,
        v1Cv = v1_cv_pct,
        kaCv = ka_cv_pct,
        q2Cv = q2_cv_pct,
        v2Cv = v2_cv_pct,
        refWeight = reference_weight_kg,
        evidenceId = evidence_source_id,
        notes = notes,
        updatedMillis = updated_at_millis,
        updatedZone = updated_at_zone
    )

    private fun User_pk_profile.toDomain(): PkParameterProfile = buildProfile(
        id = id,
        source = PkParameterSource.USER_CUSTOM,
        catalogDrugId = null,
        medicationInstanceId = medication_instance_id,
        route = route,
        formulation = formulation,
        v1 = v1_liters,
        cl = cl_l_per_h,
        v2 = v2_liters,
        q2 = q2_l_per_h,
        v3 = v3_liters,
        q3 = q3_l_per_h,
        isApparentOverF = is_apparent_over_f != 0L,
        absorptionModel = absorption_model,
        ka = ka_per_h,
        bioF = bioavailability_f,
        lag = lag_time_h,
        infusion = infusion_duration_h,
        transitCount = transit_count,
        transitRate = transit_rate_per_h,
        metName = metabolite_name,
        kMet = k_met_per_h,
        vm = vm_liters,
        clm = clm_l_per_h,
        vmax = vmax_mg_per_h,
        km = km_mg_per_l,
        halfLife = half_life_h,
        tmax = tmax_h,
        refDose = ref_dose_mg,
        refCmax = ref_cmax,
        refAuc = ref_auc_inf,
        concUnit = concentration_unit,
        clCv = cl_cv_pct,
        v1Cv = v1_cv_pct,
        kaCv = ka_cv_pct,
        q2Cv = q2_cv_pct,
        v2Cv = v2_cv_pct,
        refWeight = reference_weight_kg,
        evidenceId = evidence_source_id,
        notes = notes,
        updatedMillis = updated_at_millis,
        updatedZone = updated_at_zone
    )

    private fun buildProfile(
        id: String,
        source: PkParameterSource,
        catalogDrugId: String?,
        medicationInstanceId: String?,
        route: String,
        formulation: String?,
        v1: Double?,
        cl: Double?,
        v2: Double?,
        q2: Double?,
        v3: Double?,
        q3: Double?,
        isApparentOverF: Boolean,
        absorptionModel: String,
        ka: Double?,
        bioF: Double?,
        lag: Double?,
        infusion: Double?,
        transitCount: Long?,
        transitRate: Double?,
        metName: String?,
        kMet: Double?,
        vm: Double?,
        clm: Double?,
        vmax: Double?,
        km: Double?,
        halfLife: Double?,
        tmax: Double?,
        refDose: Double?,
        refCmax: Double?,
        refAuc: Double?,
        concUnit: String,
        clCv: Double?,
        v1Cv: Double?,
        kaCv: Double?,
        q2Cv: Double?,
        v2Cv: Double?,
        refWeight: Double,
        evidenceId: String?,
        notes: String?,
        updatedMillis: Long,
        updatedZone: String
    ): PkParameterProfile {
        val metabolite = if (metName != null && kMet != null && vm != null && clm != null) {
            PkMetaboliteParams(name = metName, kMetPerHour = kMet, vmLiters = vm, clmLitersPerHour = clm)
        } else {
            null
        }
        val nonlinear = if (vmax != null && km != null) {
            PkNonlinearParams(vmaxMgPerHour = vmax, kmMgPerLiter = km)
        } else {
            null
        }
        val iiv = if (clCv != null || v1Cv != null || kaCv != null || q2Cv != null || v2Cv != null) {
            PkIivParams(
                clCvPercent = clCv,
                v1CvPercent = v1Cv,
                kaCvPercent = kaCv,
                q2CvPercent = q2Cv,
                v2CvPercent = v2Cv
            )
        } else {
            null
        }
        return PkParameterProfile(
            id = EntityId(id),
            source = source,
            catalogDrugId = catalogDrugId?.let(::EntityId),
            medicationInstanceId = medicationInstanceId?.let(::EntityId),
            route = runCatching { AdministrationRoute.valueOf(route) }.getOrDefault(AdministrationRoute.OTHER),
            formulation = formulation,
            compartment = PkCompartmentParams(
                v1Liters = v1,
                clLitersPerHour = cl,
                v2Liters = v2,
                q2LitersPerHour = q2,
                v3Liters = v3,
                q3LitersPerHour = q3,
                isApparentOverF = isApparentOverF
            ),
            absorption = PkAbsorptionParams(
                model = runCatching { PkAbsorptionModel.valueOf(absorptionModel) }
                    .getOrDefault(PkAbsorptionModel.FIRST_ORDER),
                kaPerHour = ka,
                bioavailabilityF = bioF,
                lagTimeHours = lag,
                infusionDurationHours = infusion,
                transitCount = transitCount?.toInt(),
                transitRatePerHour = transitRate
            ),
            metabolite = metabolite,
            nonlinear = nonlinear,
            nca = PkNcaParams(
                halfLifeHours = halfLife,
                tmaxHours = tmax,
                referenceDoseMg = refDose,
                referenceCmax = refCmax,
                referenceAucInf = refAuc,
                concentrationUnit = concUnit
            ),
            iiv = iiv,
            referenceWeightKg = refWeight,
            evidenceSourceId = evidenceId?.let(::EntityId),
            notes = notes,
            updatedAt = RecordedTime(updatedMillis, updatedZone)
        )
    }
}
