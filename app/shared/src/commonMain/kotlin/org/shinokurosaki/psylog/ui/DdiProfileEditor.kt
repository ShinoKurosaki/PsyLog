package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.shinokurosaki.psylog.core.domain.model.DrugDdiProfile
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeModifier
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeSubstrate
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietConnectedButtonGroup
import org.shinokurosaki.psylog.ui.theme.QuietDeleteButton
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton

private val COMMON_ENZYMES = listOf(
    "CYP1A2",
    "CYP2B6",
    "CYP2C9",
    "CYP2C19",
    "CYP2D6",
    "CYP3A4",
    "UGT1A4",
    "UGT2B7",
    "P-gp",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuietDdiProfileEditor(
    initial: DrugDdiProfile?,
    enabled: Boolean,
    onSave: (DrugDdiProfile?) -> Unit,
) {
    val c = QLColors
    var substrates by remember(initial) { mutableStateOf(initial?.substrates.orEmpty()) }
    var modifiers by remember(initial) { mutableStateOf(initial?.modifiers.orEmpty()) }
    var pdTags by remember(initial) { mutableStateOf(initial?.pdRiskTags.orEmpty().toSet()) }
    var notes by remember(initial) { mutableStateOf(initial?.notes.orEmpty()) }

    // Draft inputs for adding a substrate
    var subEnzyme by remember { mutableStateOf("CYP2D6") }
    var subFm by remember { mutableStateOf("") }
    var subRole by remember { mutableStateOf(SubstrateRole.MAJOR) }
    var subProdrug by remember { mutableStateOf(false) }

    // Draft inputs for adding a modifier
    var modEnzyme by remember { mutableStateOf("CYP2D6") }
    var modAction by remember { mutableStateOf(EnzymeModifierAction.STRONG_INHIBITOR) }
    var modKi by remember { mutableStateOf("") }
    var modFold by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Section 1: Substrates
        Text("代谢底物（作为受害药）", style = MaterialTheme.typography.labelLarge, color = c.ink)
        if (substrates.isEmpty()) {
            Text("暂无底物酶配置", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
        } else {
            substrates.forEachIndexed { idx, s ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val meta = buildList {
                        add(s.role.zhLabel())
                        s.fm?.let { add("fm=${fmtNum(it)}") }
                        if (s.isProdrugActivation) add("前药活化")
                    }.joinToString(" · ")
                    Text(
                        text = "${s.enzyme}（$meta）",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    QuietDeleteButton(
                        text = "移除",
                        onClick = { substrates = substrates.filterIndexed { i, _ -> i != idx } },
                        enabled = enabled,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            COMMON_ENZYMES.forEach { enz ->
                QuietPill(
                    text = enz,
                    highlighted = subEnzyme.equals(enz, ignoreCase = true),
                    onClick = { subEnzyme = enz },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(subEnzyme, { subEnzyme = it }, "酶/转运体", Modifier.weight(1f))
            QuietTextField(subFm, { subFm = it }, "fm (0–1 可选)", Modifier.weight(0.9f))
        }
        QuietConnectedButtonGroup(
            options = SubstrateRole.entries,
            selected = subRole,
            labelOf = { it.zhLabel() },
            onSelect = { subRole = it },
            inPlate = true,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuietPill(
                text = if (subProdrug) "前药活化途径：是" else "前药活化途径：否",
                rose = subProdrug,
                onClick = { subProdrug = !subProdrug },
            )
            QuietTonalButton(
                text = "+ 添加底物",
                onClick = {
                    val enz = subEnzyme.trim()
                    if (enz.isNotEmpty()) {
                        val fmVal = subFm.trim().toDoubleOrNull()?.takeIf { it > 0.0 }?.coerceAtMost(1.0)
                        substrates = substrates + DrugEnzymeSubstrate(
                            enzyme = enz,
                            fm = fmVal,
                            role = subRole,
                            isProdrugActivation = subProdrug,
                        )
                        subFm = ""
                        subProdrug = false
                    }
                },
                enabled = enabled && subEnzyme.isNotBlank(),
            )
        }

        // Section 2: Modifiers
        Text("酶抑制 / 诱导（作为影响药）", style = MaterialTheme.typography.labelLarge, color = c.ink)
        if (modifiers.isEmpty()) {
            Text("暂无酶抑/酶诱配置", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
        } else {
            modifiers.forEachIndexed { idx, m ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val meta = buildList {
                        add(m.action.zhLabel())
                        m.kiMgPerLiter?.let { add("Ki=${fmtNum(it)} mg/L") }
                        m.foldEffect?.let { add("系数 ${fmtNum(it)}×") }
                    }.joinToString(" · ")
                    Text(
                        text = "${m.enzyme}（$meta）",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    QuietDeleteButton(
                        text = "移除",
                        onClick = { modifiers = modifiers.filterIndexed { i, _ -> i != idx } },
                        enabled = enabled,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            COMMON_ENZYMES.forEach { enz ->
                QuietPill(
                    text = enz,
                    highlighted = modEnzyme.equals(enz, ignoreCase = true),
                    onClick = { modEnzyme = enz },
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EnzymeModifierAction.entries.forEach { action ->
                QuietPill(
                    text = action.zhLabel(),
                    highlighted = modAction == action && action.isInducer,
                    rose = modAction == action && action.isInhibitor,
                    onClick = { modAction = action },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietTextField(modEnzyme, { modEnzyme = it }, "酶/转运体", Modifier.weight(1f))
            QuietTextField(modKi, { modKi = it }, "Ki (mg/L)", Modifier.weight(0.85f))
            QuietTextField(modFold, { modFold = it }, "活性倍数", Modifier.weight(0.85f))
        }
        QuietTonalButton(
            text = "+ 添加酶抑/酶诱",
            onClick = {
                val enz = modEnzyme.trim()
                if (enz.isNotEmpty()) {
                    modifiers = modifiers + DrugEnzymeModifier(
                        enzyme = enz,
                        action = modAction,
                        kiMgPerLiter = modKi.trim().toDoubleOrNull()?.takeIf { it > 0.0 },
                        foldEffect = modFold.trim().toDoubleOrNull()?.takeIf { it > 0.0 },
                    )
                    modKi = ""
                    modFold = ""
                }
            },
            enabled = enabled && modEnzyme.isNotBlank(),
        )

        // Section 3: Pharmacodynamic risk overlap tags
        Text("药效风险叠加标签（PD）", style = MaterialTheme.typography.labelLarge, color = c.ink)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PdRiskTag.entries.forEach { tag ->
                val selected = tag in pdTags
                QuietPill(
                    text = tag.zhLabel(),
                    rose = selected,
                    onClick = {
                        pdTags = if (selected) pdTags - tag else pdTags + tag
                    },
                )
            }
        }

        QuietTextField(notes, { notes = it }, "DDI 备注 / 文献来源说明（可选）", singleLine = false, minLines = 2)

        QuietPrimaryButton(
            text = "保存 DDI 属性",
            onClick = {
                val built = DrugDdiProfile(
                    substrates = substrates,
                    modifiers = modifiers,
                    pdRiskTags = pdTags.toList(),
                    evidenceSourceId = initial?.evidenceSourceId,
                    notes = notes.trim().ifBlank { null },
                )
                onSave(if (built.isEmpty()) null else built)
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
