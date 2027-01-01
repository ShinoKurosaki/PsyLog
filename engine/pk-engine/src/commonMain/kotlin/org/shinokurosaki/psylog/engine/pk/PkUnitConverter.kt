package org.shinokurosaki.psylog.engine.pk

object PkUnitConverter {

    /**
     * Converts a dose quantity into internal milligrams (mg). Returns null for unrecognized units.
     */
    fun doseToMg(value: Double, unit: String): Double? {
        if (!value.isFinite() || value < 0.0) return null
        return when (unit.trim().lowercase()) {
            "mg" -> value
            "mcg", "ug", "µg", "μg" -> value * 1e-3
            "g" -> value * 1e3
            "ng" -> value * 1e-6
            else -> null
        }
    }

    /**
     * Multiplier to convert internal concentration (mg/L == ug/mL) to the target display unit.
     */
    fun mgPerLiterFactorTo(concentrationUnit: String): Double? {
        return when (concentrationUnit.trim().lowercase().replace(" ", "")) {
            "mg/l", "ug/ml", "mcg/ml", "µg/ml", "μg/ml" -> 1.0
            "ng/ml", "ug/l", "mcg/l", "µg/l", "μg/l" -> 1_000.0
            "pg/ml", "ng/l" -> 1_000_000.0
            "mg/ml", "g/l" -> 1e-3
            else -> null
        }
    }

    fun toMgPerLiter(value: Double, concentrationUnit: String): Double? {
        val factor = mgPerLiterFactorTo(concentrationUnit) ?: return null
        return value / factor
    }

    fun fromMgPerLiter(mgPerLiter: Double, concentrationUnit: String): Double {
        val factor = mgPerLiterFactorTo(concentrationUnit) ?: 1_000.0
        return mgPerLiter * factor
    }
}
