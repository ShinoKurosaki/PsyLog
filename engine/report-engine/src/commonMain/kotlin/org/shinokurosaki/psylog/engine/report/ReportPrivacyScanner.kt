package org.shinokurosaki.psylog.engine.report

import org.shinokurosaki.psylog.core.domain.model.Report

enum class PrivacySeverity {
    INFO,
    WARNING
}

data class PrivacyFinding(
    val code: String,
    val severity: PrivacySeverity,
    val message: String
)

object ReportPrivacyScanner {

    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val PHONE_REGEX = Regex("""(?<!\d)(?:\+?\d[\d\s-]{7,}\d)(?!\d)""")

    fun scan(
        report: Report,
        markdownContent: String,
        manifest: ReportSnapshotManifest
    ): List<PrivacyFinding> {
        val findings = mutableListOf<PrivacyFinding>()

        if (EMAIL_REGEX.containsMatchIn(markdownContent)) {
            findings += PrivacyFinding(
                code = "EMAIL_DETECTED",
                severity = PrivacySeverity.WARNING,
                message = "Markdown content appears to contain an email address."
            )
        }

        if (PHONE_REGEX.containsMatchIn(markdownContent)) {
            findings += PrivacyFinding(
                code = "PHONE_DETECTED",
                severity = PrivacySeverity.WARNING,
                message = "Markdown content appears to contain a phone-like number sequence."
            )
        }

        val missingRefs = manifest.references.filter { it.status == ReferenceResolutionStatus.MISSING }
        if (missingRefs.isNotEmpty()) {
            findings += PrivacyFinding(
                code = "MISSING_REFERENCES",
                severity = PrivacySeverity.WARNING,
                message = "${missingRefs.size} referenced record(s) could not be found."
            )
        }

        val refsWithNotes = manifest.references.filter { !it.details["notes"].isNullOrBlank() }
        if (refsWithNotes.isNotEmpty()) {
            findings += PrivacyFinding(
                code = "EMBEDDED_NOTES",
                severity = PrivacySeverity.INFO,
                message = "${refsWithNotes.size} referenced record(s) include free-text notes; review before sharing '${report.title}'."
            )
        }

        return findings
    }
}
