package com.faire.seo

import kotlin.math.abs

internal object ProductMetaDescriptionTruncator {
    private const val IDEAL_SEO_DESCRIPTION_LENGTH = 160

    fun truncateDescriptionForMetaTag(description: String?): String? {
        if (description.isNullOrBlank()) {
            return null
        }

        val trimmed = description.trim()

        val truncated = if (trimmed.length <= IDEAL_SEO_DESCRIPTION_LENGTH) {
            trimmed
        } else {
            var closestBreakPosition: Int? = null
            var closestDistance = Int.MAX_VALUE

            for (i in trimmed.indices) {
                if (trimmed[i] == '.' || trimmed[i] == '\n') {
                    val position = i + 1
                    val distance = abs(position - IDEAL_SEO_DESCRIPTION_LENGTH)

                    if (distance < closestDistance || (distance == closestDistance && position > closestBreakPosition!!)) {
                        closestBreakPosition = position
                        closestDistance = distance
                    }
                }
            }

            if (closestBreakPosition != null) {
                trimmed.take(closestBreakPosition).trim()
            } else {
                trimmed
            }
        }

        return truncated.replace(Regex("\\s+"), " ").trim()
    }
}
