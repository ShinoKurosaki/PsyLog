package org.shinokurosaki.psylog.core.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.shinokurosaki.psylog.core.common.EntityId
import org.shinokurosaki.psylog.core.domain.model.DrugDdiProfile
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeModifier
import org.shinokurosaki.psylog.core.domain.model.DrugEnzymeSubstrate
import org.shinokurosaki.psylog.core.domain.model.EnzymeModifierAction
import org.shinokurosaki.psylog.core.domain.model.PdRiskTag
import org.shinokurosaki.psylog.core.domain.model.SubstrateRole

@Serializable
private data class StoredDdiProfile(
    val substrates: List<StoredEnzymeSubstrate> = emptyList(),
    val modifiers: List<StoredEnzymeModifier> = emptyList(),
    val pdRiskTags: List<String> = emptyList(),
    val evidenceSourceId: String? = null,
    val notes: String? = null
)

@Serializable
private data class StoredEnzymeSubstrate(
    val enzyme: String,
    val fm: Double? = null,
    val role: String = "MAJOR",
    val isProdrugActivation: Boolean = false
)

@Serializable
private data class StoredEnzymeModifier(
    val enzyme: String,
    val action: String,
    val kiMgPerLiter: Double? = null,
    val foldEffect: Double? = null
)

internal object DdiProfileStorageCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
    }

    fun encode(profile: DrugDdiProfile?): String? {
        if (profile == null || profile.isEmpty()) return null
        val stored = StoredDdiProfile(
            substrates = profile.substrates.mapNotNull { s ->
                val enzyme = s.enzyme.trim()
                if (enzyme.isEmpty()) null else StoredEnzymeSubstrate(
                    enzyme = enzyme,
                    fm = s.fm?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0),
                    role = s.role.name,
                    isProdrugActivation = s.isProdrugActivation
                )
            },
            modifiers = profile.modifiers.mapNotNull { m ->
                val enzyme = m.enzyme.trim()
                if (enzyme.isEmpty()) null else StoredEnzymeModifier(
                    enzyme = enzyme,
                    action = m.action.name,
                    kiMgPerLiter = m.kiMgPerLiter?.takeIf { it.isFinite() && it > 0.0 },
                    foldEffect = m.foldEffect?.takeIf { it.isFinite() && it > 0.0 }
                )
            },
            pdRiskTags = profile.pdRiskTags.distinct().map { it.name },
            evidenceSourceId = profile.evidenceSourceId?.value?.trim()?.ifEmpty { null },
            notes = profile.notes?.trim()?.ifEmpty { null }
        )
        return json.encodeToString(StoredDdiProfile.serializer(), stored)
    }

    fun decode(raw: String?): DrugDdiProfile? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty()) return null
        val stored = runCatching {
            json.decodeFromString(StoredDdiProfile.serializer(), text)
        }.getOrNull() ?: return null

        val profile = DrugDdiProfile(
            substrates = stored.substrates.mapNotNull { s ->
                val enzyme = s.enzyme.trim()
                if (enzyme.isEmpty()) null else DrugEnzymeSubstrate(
                    enzyme = enzyme,
                    fm = s.fm?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0),
                    role = enumOrDefault(s.role, SubstrateRole.MAJOR),
                    isProdrugActivation = s.isProdrugActivation
                )
            },
            modifiers = stored.modifiers.mapNotNull { m ->
                val enzyme = m.enzyme.trim()
                val action = runCatching {
                    EnzymeModifierAction.valueOf(m.action.trim().uppercase())
                }.getOrNull()
                if (enzyme.isEmpty() || action == null) null else DrugEnzymeModifier(
                    enzyme = enzyme,
                    action = action,
                    kiMgPerLiter = m.kiMgPerLiter?.takeIf { it.isFinite() && it > 0.0 },
                    foldEffect = m.foldEffect?.takeIf { it.isFinite() && it > 0.0 }
                )
            },
            pdRiskTags = stored.pdRiskTags.mapNotNull { rawTag ->
                runCatching { PdRiskTag.valueOf(rawTag.trim().uppercase()) }.getOrNull()
            }.distinct(),
            evidenceSourceId = stored.evidenceSourceId?.trim()?.takeIf { it.isNotEmpty() }?.let(::EntityId),
            notes = stored.notes?.trim()?.ifEmpty { null }
        )
        return if (profile.isEmpty()) null else profile
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String, fallback: T): T {
        val normalized = raw.trim().uppercase()
        return enumValues<T>().firstOrNull { it.name == normalized } ?: fallback
    }
}
