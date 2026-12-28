package com.thisisvista.dnssniperx.data

/**
 * User-selectable scan speed. [workers] is a ceiling, not a guarantee:
 * [ScanResourcePolicy] still lowers parallelism for heat, battery, and
 * power-save mode, and pauses the scan at critical thermal state.
 */
enum class ScanSpeedMode(val workers: Int, val label: String) {
    ECO(2, "Eco"),
    BALANCED(6, "Balanced"),
    FAST(12, "Fast");

    companion object {
        val DEFAULT = BALANCED

        fun fromName(name: String?): ScanSpeedMode =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
