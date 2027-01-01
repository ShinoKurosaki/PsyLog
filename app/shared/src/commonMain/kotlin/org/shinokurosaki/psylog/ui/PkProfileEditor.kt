package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.domain.model.AdministrationRoute
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionModel
import org.shinokurosaki.psylog.core.domain.model.PkAbsorptionParams
import org.shinokurosaki.psylog.core.domain.model.PkCompartmentParams
import org.shinokurosaki.psylog.core.domain.model.PkIivParams
import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import org.shinokurosaki.psylog.core.domain.model.PkParameterProfile
import org.shinokurosaki.psylog.core.domain.model.PkParameterSource
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietTextField

/**
 * Reusable Quiet Ledger PK parameter editor used inside LibraryScreen
 * for both Personal Medications (USER_CUSTOM) and Catalog Drugs (CATALOG_BUNDLED).
 */
@Composable
fun QuietPkProfileEditor(
    source: PkParameterSource,
    route: AdministrationRoute,
    onRouteChange: (AdministrationRoute) -> Unit,
    catalogDrugId: EntityId? = null,
    medicationInstanceId: EntityId? = null,
    initial: PkParameterProfile?,
    defaultFormulation: String? = null,
    onSave: (PkParameterProfile) -> Unit,
) {
    val c = QLColors
    var formulation by remember(initial, route, defaultFormulation) {
        mutableStateOf(initial?.formulation ?: defaultFormulation.orEmpty())
    }
    var halfLife by remember(initial, route) { mutableStateOf(initial?.nca?.halfLifeHours?.toString().orEmpty()) }
    var tmax by remember(initial, route) { mutableStateOf(initial?.nca?.tmaxHours?.toString().orEmpty()) }
    var refDose by remember(initial, route) { mutableStateOf(initial?.nca?.referenceDoseMg?.toString().orEmpty()) }
    var refCmax by remember(initial, route) { mutableStateOf(initial?.nca?.referenceCmax?.toString().orEmpty()) }
    var refAuc by remember(initial, route) { mutableStateOf(initial?.nca?.referenceAucInf?.toString().orEmpty()) }
    var concUnit by remember(initial, route) { mutableStateOf(initial?.nca?.concentrationUnit ?: "ng/mL") }

    var v1 by remember(initial, route) { mutableStateOf(initial?.compartment?.v1Liters?.toString().orEmpty()) }
    var cl by remember(initial, route) { mutableStateOf(initial?.compartment?.clLitersPerHour?.toString().orEmpty()) }
    var ka by remember(initial, route) { mutableStateOf(initial?.absorption?.kaPerHour?.toString().orEmpty()) }
    var v2 by remember(initial, route) { mutableStateOf(initial?.compartment?.v2Liters?.toString().orEmpty()) }
    var q2 by remember(initial, route) { mutableStateOf(initial?.compartment?.q2LitersPerHour?.toString().orEmpty()) }
    var clCv by remember(initial, route) { mutableStateOf(initial?.iiv?.clCvPercent?.toString().orEmpty()) }
    var v1Cv by remember(initial, route) { mutableStateOf(initial?.iiv?.v1CvPercent?.toString().orEmpty()) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AdministrationRoute.entries.forEach { candidate ->
                QuietPill(
                    text = candidate.zhLabel(),
                    highlighted = route == candidate,
                    onClick = { onRouteChange(candidate) },
                )
            }
        }

        QuietTextField(
            value = formulation,
            onValueChange = { formulation = it },
            label = "片剂种类 / 剂型（可选，如 速释片 / 缓释片 / 肠溶片）",
        )

        Text("说明书 NCA 参数", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(halfLife, { halfLife = it }, "t1/2 (h)", Modifier.weight(1f))
            QuietTextField(tmax, { tmax = it }, "Tmax (h)", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(refDose, { refDose = it }, "参考剂量 mg", Modifier.weight(1f))
            QuietTextField(concUnit, { concUnit = it }, "浓度单位", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(refCmax, { refCmax = it }, "Cmax", Modifier.weight(1f))
            QuietTextField(refAuc, { refAuc = it }, "AUC0-∞", Modifier.weight(1f))
        }

        Text("房室与 PopPK 参数（可选）", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(v1, { v1 = it }, "V1/F (L)", Modifier.weight(1f))
            QuietTextField(cl, { cl = it }, "CL/F (L/h)", Modifier.weight(1f))
            QuietTextField(ka, { ka = it }, "ka (1/h)", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(v2, { v2 = it }, "V2 (L)", Modifier.weight(1f))
            QuietTextField(q2, { q2 = it }, "Q2 (L/h)", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(clCv, { clCv = it }, "CL CV%", Modifier.weight(1f))
            QuietTextField(v1Cv, { v1Cv = it }, "V1 CV%", Modifier.weight(1f))
        }

        QuietPrimaryButton(
            text = "保存 PK 参数",
            onClick = {
                val clCvVal = clCv.toDoubleOrNull()
                val v1CvVal = v1Cv.toDoubleOrNull()
                val iiv = if (clCvVal != null || v1CvVal != null) {
                    PkIivParams(clCvPercent = clCvVal, v1CvPercent = v1CvVal)
                } else {
                    null
                }
                val normalizedForm = formulation.trim().ifBlank { null }
                val preserveId = initial != null &&
                    initial.source == source &&
                    initial.route == route &&
                    initial.formulation?.trim()?.lowercase() == normalizedForm?.lowercase()
                onSave(
                    PkParameterProfile(
                        id = if (preserveId) initial.id else EntityId.random(),
                        source = source,
                        catalogDrugId = if (source == PkParameterSource.CATALOG_BUNDLED) catalogDrugId else null,
                        medicationInstanceId = if (source == PkParameterSource.USER_CUSTOM) medicationInstanceId else null,
                        route = route,
                        formulation = normalizedForm,
                        compartment = PkCompartmentParams(
                            v1Liters = v1.toDoubleOrNull(),
                            clLitersPerHour = cl.toDoubleOrNull(),
                            v2Liters = v2.toDoubleOrNull(),
                            q2LitersPerHour = q2.toDoubleOrNull(),
                        ),
                        absorption = PkAbsorptionParams(
                            model = PkAbsorptionModel.FIRST_ORDER,
                            kaPerHour = ka.toDoubleOrNull(),
                        ),
                        nca = PkNcaParams(
                            halfLifeHours = halfLife.toDoubleOrNull(),
                            tmaxHours = tmax.toDoubleOrNull(),
                            referenceDoseMg = refDose.toDoubleOrNull(),
                            referenceCmax = refCmax.toDoubleOrNull(),
                            referenceAucInf = refAuc.toDoubleOrNull(),
                            concentrationUnit = concUnit.trim().ifEmpty { "ng/mL" },
                        ),
                        iiv = iiv,
                        updatedAt = RecordedTime.now(),
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
