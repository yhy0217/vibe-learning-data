package com.faire.shipments.ups_dap

internal object UpsDapAddressSanitizer {
    fun sanitizeStreet(line: String?): String? {
        if (line == null) return null
        val transformed = STREET_RULES.fold(line) { acc, (regex, replacement) -> regex.replace(acc, replacement) }
        return transformed.replace(WHITESPACE_RUN, " ").trimStart()
    }

    fun sanitizeCity(city: String?): String? {
        if (city == null) return null
        val expanded = CITY_EXPANSIONS.fold(city) { acc, (regex, replacement) -> regex.replace(acc, replacement) }
        val withoutRemovals = CITY_REMOVALS.fold(expanded) { acc, regex -> regex.replace(acc, "") }
        return withoutRemovals.replace(WHITESPACE_RUN, " ").trim()
    }

    // Longest variants come first so "Northwest" is matched before "North".
    private val STREET_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(?i)\\bNortheast\\b") to "NE",
        Regex("(?i)\\bNorthwest\\b") to "NW",
        Regex("(?i)\\bSoutheast\\b") to "SE",
        Regex("(?i)\\bSouthwest\\b") to "SW",
        Regex("(?i)\\bNorth\\b") to "N",
        Regex("(?i)\\bSouth\\b") to "S",
        Regex("(?i)\\bEast\\b") to "E",
        Regex("(?i)\\bWest\\b") to "W",
        Regex("(?i)\\bBoulevard\\b") to "Blvd",
        Regex("(?i)\\bParkway\\b") to "Pky",
    )

    private val CITY_EXPANSIONS: List<Pair<Regex, String>> = listOf(
        Regex("(?i)\\bMtn\\b\\.?") to "Mountain",
        Regex("(?i)\\bMt\\b\\.?") to "Mountain",
        Regex("(?i)\\bSte\\b\\.?") to "Sainte",
        Regex("(?i)\\bSt\\b\\.?") to "Saint",
        Regex("(?i)\\bFt\\b\\.?") to "Fort",
    )

    private val CITY_REMOVALS: List<Regex> = listOf(
        Regex("(?i)\\bTownship\\b"),
    )

    private val WHITESPACE_RUN: Regex = Regex("\\s+")
}
