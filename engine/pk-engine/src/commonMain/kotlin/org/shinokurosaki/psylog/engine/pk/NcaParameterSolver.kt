package org.shinokurosaki.psylog.engine.pk

import org.shinokurosaki.psylog.core.domain.model.PkNcaParams
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

data class NcaInversionResult(
    val kePerHour: Double,
    val kaPerHour: Double?,
    val clOverFLitersPerHour: Double?,
    val vdOverFLiters: Double?,
    val notes: List<String> = emptyList()
)

/**
 * Inverts standard drug-label Non-Compartmental Analysis (NCA) values (t1/2, Tmax, Cmax, AUC0-inf)
 * into 1-compartment physiological/micro-constant parameters.
 */
object NcaParameterSolver {

    private val LN2 = ln(2.0)

    fun solveKe(halfLifeHours: Double): Double? {
        if (!halfLifeHours.isFinite() || halfLifeHours <= 0.0) return null
        return LN2 / halfLifeHours
    }

    /**
     * Solves Tmax = ln(ka / ke) / (ka - ke) for ka > 0.
     * Handles the boundary ka == ke (where Tmax == 1 / ke) and flip-flop kinetics (ka < ke).
     */
    fun solveKaFromTmax(tmaxHours: Double, kePerHour: Double): Double? {
        if (!tmaxHours.isFinite() || tmaxHours <= 0.0 || !kePerHour.isFinite() || kePerHour <= 0.0) {
            return null
        }

        // Let r = ka / ke. Then y = ke * Tmax = ln(r) / (r - 1) = g(r), strictly decreasing for r > 0.
        val y = kePerHour * tmaxHours
        if (abs(y - 1.0) < 1e-6) {
            return kePerHour
        }

        fun g(r: Double): Double = ln(r) / (r - 1.0)

        return if (y < 1.0) {
            // Normal absorption: ka > ke => r > 1
            var lo = 1.0 + 1e-9
            var hi = 2.0
            while (g(hi) > y && hi < 1e9) {
                hi *= 2.0
            }
            repeat(90) {
                val mid = 0.5 * (lo + hi)
                if (g(mid) > y) lo = mid else hi = mid
            }
            0.5 * (lo + hi) * kePerHour
        } else {
            // Flip-flop kinetics: ka < ke => 0 < r < 1
            var hi = 1.0 - 1e-9
            var lo = 0.5
            while (g(lo) < y && lo > 1e-12) {
                lo *= 0.5
            }
            repeat(90) {
                val mid = 0.5 * (lo + hi)
                if (g(mid) > y) lo = mid else hi = mid
            }
            0.5 * (lo + hi) * kePerHour
        }
    }

    /**
     * Inverts NCA parameters into (ke, ka, CL/F, Vd/F) in internal units (h^-1, L/h, L).
     */
    fun invert(nca: PkNcaParams): NcaInversionResult? {
        val tHalf = nca.halfLifeHours ?: return null
        val ke = solveKe(tHalf) ?: return null
        val notes = mutableListOf<String>()

        val ka = nca.tmaxHours?.let { tmax ->
            val solved = solveKaFromTmax(tmax, ke)
            if (solved != null && abs(solved - ke) / ke < 1e-5) {
                notes += "Boundary condition ka == ke (Tmax == 1/ke) handled."
            } else if (solved != null && solved < ke) {
                notes += "Flip-flop kinetics inferred from Tmax > 1/ke (ka < ke)."
            }
            solved
        }

        val doseMg = nca.referenceDoseMg?.takeIf { it.isFinite() && it > 0.0 }
        var clOverF: Double? = null
        var vdOverF: Double? = null

        val aucRaw = nca.referenceAucInf?.takeIf { it.isFinite() && it > 0.0 }
        if (doseMg != null && aucRaw != null) {
            val aucMgHourPerL = PkUnitConverter.toMgPerLiter(aucRaw, nca.concentrationUnit)
            if (aucMgHourPerL != null && aucMgHourPerL > 0.0) {
                clOverF = doseMg / aucMgHourPerL
                vdOverF = clOverF / ke
                notes += "Derived CL/F and Vd/F from reference Dose & AUC0-inf."
            }
        }

        val cmaxRaw = nca.referenceCmax?.takeIf { it.isFinite() && it > 0.0 }
        val tmax = nca.tmaxHours?.takeIf { it.isFinite() && it > 0.0 }
        if (vdOverF == null && doseMg != null && cmaxRaw != null && tmax != null) {
            val cmaxMgPerL = PkUnitConverter.toMgPerLiter(cmaxRaw, nca.concentrationUnit)
            if (cmaxMgPerL != null && cmaxMgPerL > 0.0) {
                // Exact 1-compartment identity at peak: Cmax = (D / (Vd/F)) * exp(-ke * Tmax)
                vdOverF = (doseMg * exp(-ke * tmax)) / cmaxMgPerL
                clOverF = ke * vdOverF
                notes += "Derived Vd/F and CL/F from reference Dose, Cmax & Tmax."
            }
        }

        return NcaInversionResult(
            kePerHour = ke,
            kaPerHour = ka,
            clOverFLitersPerHour = clOverF,
            vdOverFLiters = vdOverF,
            notes = notes
        )
    }
}
