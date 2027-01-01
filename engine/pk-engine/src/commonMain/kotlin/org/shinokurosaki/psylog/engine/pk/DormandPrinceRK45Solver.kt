package org.shinokurosaki.psylog.engine.pk

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin adaptive Dormand-Prince RK45 ODE integrator for arbitrary multi-compartment PK state vectors.
 * Handles discontinuous dosing impulses cleanly by stepping segment-by-segment between event times.
 */
object DormandPrinceRK45Solver {

    private const val C2 = 1.0 / 5.0
    private const val C3 = 3.0 / 10.0
    private const val C4 = 4.0 / 5.0
    private const val C5 = 8.0 / 9.0

    private const val A21 = 1.0 / 5.0

    private const val A31 = 3.0 / 40.0
    private const val A32 = 9.0 / 40.0

    private const val A41 = 44.0 / 45.0
    private const val A42 = -56.0 / 15.0
    private const val A43 = 32.0 / 9.0

    private const val A51 = 19372.0 / 6561.0
    private const val A52 = -25360.0 / 2187.0
    private const val A53 = 64448.0 / 6561.0
    private const val A54 = -212.0 / 729.0

    private const val A61 = 9017.0 / 3168.0
    private const val A62 = -355.0 / 33.0
    private const val A63 = 46732.0 / 5247.0
    private const val A64 = 49.0 / 176.0
    private const val A65 = -5103.0 / 18656.0

    private const val B1 = 35.0 / 384.0
    private const val B3 = 500.0 / 1113.0
    private const val B4 = 125.0 / 192.0
    private const val B5 = -2187.0 / 6784.0
    private const val B6 = 11.0 / 84.0

    private const val E1 = 71.0 / 57600.0
    private const val E3 = -71.0 / 16695.0
    private const val E4 = 71.0 / 1920.0
    private const val E5 = -17253.0 / 339200.0
    private const val E6 = 22.0 / 525.0
    private const val E7 = -1.0 / 40.0

    /**
     * Integrates `y` in place from `tStart` to `tEnd` (`tEnd >= tStart`).
     */
    fun integrateInterval(
        tStart: Double,
        tEnd: Double,
        y: DoubleArray,
        derivative: (t: Double, state: DoubleArray, out: DoubleArray) -> Unit,
        rtol: Double = 1e-6,
        atol: Double = 1e-9,
        maxStep: Double = 0.5,
        minStep: Double = 1e-7,
        maxIterations: Int = 50_000
    ) {
        if (tEnd <= tStart + 1e-12) return

        val n = y.size
        val k1 = DoubleArray(n)
        val k2 = DoubleArray(n)
        val k3 = DoubleArray(n)
        val k4 = DoubleArray(n)
        val k5 = DoubleArray(n)
        val k6 = DoubleArray(n)
        val k7 = DoubleArray(n)
        val yStage = DoubleArray(n)
        val yNext = DoubleArray(n)

        var t = tStart
        var h = min(maxStep, max(minStep, (tEnd - tStart) * 0.1))
        var iterations = 0

        derivative(t, y, k1)

        while (t < tEnd - 1e-12 && iterations < maxIterations) {
            iterations++
            val remaining = tEnd - t
            if (h > remaining) h = remaining

            for (i in 0 until n) yStage[i] = y[i] + h * A21 * k1[i]
            derivative(t + C2 * h, yStage, k2)

            for (i in 0 until n) yStage[i] = y[i] + h * (A31 * k1[i] + A32 * k2[i])
            derivative(t + C3 * h, yStage, k3)

            for (i in 0 until n) yStage[i] = y[i] + h * (A41 * k1[i] + A42 * k2[i] + A43 * k3[i])
            derivative(t + C4 * h, yStage, k4)

            for (i in 0 until n) yStage[i] = y[i] + h * (A51 * k1[i] + A52 * k2[i] + A53 * k3[i] + A54 * k4[i])
            derivative(t + C5 * h, yStage, k5)

            for (i in 0 until n) {
                yStage[i] = y[i] + h * (A61 * k1[i] + A62 * k2[i] + A63 * k3[i] + A64 * k4[i] + A65 * k5[i])
            }
            derivative(t + h, yStage, k6)

            for (i in 0 until n) {
                yNext[i] = y[i] + h * (B1 * k1[i] + B3 * k3[i] + B4 * k4[i] + B5 * k5[i] + B6 * k6[i])
            }
            derivative(t + h, yNext, k7)

            var errSumSq = 0.0
            for (i in 0 until n) {
                val err = h * (E1 * k1[i] + E3 * k3[i] + E4 * k4[i] + E5 * k5[i] + E6 * k6[i] + E7 * k7[i])
                val scale = atol + rtol * max(abs(y[i]), abs(yNext[i]))
                val ratio = err / scale
                errSumSq += ratio * ratio
            }
            val errNorm = sqrt(errSumSq / n)

            if (errNorm <= 1.0 || h <= minStep * 1.05) {
                t += h
                for (i in 0 until n) {
                    // Guard numerical micro-negatives in physical drug amounts.
                    y[i] = if (yNext[i] < 0.0 && yNext[i] > -1e-12) 0.0 else max(0.0, yNext[i])
                    k1[i] = k7[i]
                }
                val factor = if (errNorm == 0.0) {
                    5.0
                } else {
                    min(5.0, max(0.2, 0.9 * errNorm.pow(-0.2)))
                }
                h = min(maxStep, max(minStep, h * factor))
            } else {
                val factor = max(0.1, min(0.5, 0.9 * errNorm.pow(-0.25)))
                h = max(minStep, h * factor)
            }
        }
    }
}
