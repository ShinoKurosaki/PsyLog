package org.shinokurosaki.psylog.core.domain.model

enum class MedicationStatus {
    ACTIVE,
    PAUSED,
    DISCONTINUED,
    ARCHIVED
}

enum class DoseRecordStatus {
    TAKEN,
    NOT_TAKEN,
    UNKNOWN,
    CORRECTED
}

enum class AdministrationRoute {
    ORAL,
    SUBLINGUAL,
    INTRANASAL,
    INJECTION,
    TRANSDERMAL,
    INHALATION,
    OTHER
}

enum class ReportVisibility {
    PRIVATE,
    UNLISTED,
    PUBLIC
}
