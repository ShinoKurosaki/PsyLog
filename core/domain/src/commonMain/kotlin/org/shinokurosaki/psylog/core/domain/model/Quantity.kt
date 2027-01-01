package org.shinokurosaki.psylog.core.domain.model

import org.shinokurosaki.psylog.core.common.DecimalAmount

data class Quantity(
    val value: DecimalAmount,
    val unit: String
) {
    init {
        require(unit.isNotBlank()) { "Quantity unit must not be blank" }
    }
}
