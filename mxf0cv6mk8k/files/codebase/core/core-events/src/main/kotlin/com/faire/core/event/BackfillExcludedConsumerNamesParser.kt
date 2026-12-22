package com.faire.core.event

import com.faire.api.requireRequest

private const val MAX_EXCLUDED_CONSUMER_NAMES = 50

internal object BackfillExcludedConsumerNamesParser {
    fun parseForTarget(raw: String?, targetServiceName: String): Set<String> {
        val parsed = parse(raw)
        requireRequest(
            parsed.isEmpty() || targetServiceName != PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE,
        ) {
            "excludedConsumerNames cannot be used with ${PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE}. " +
                "Specify a single targetServiceName."
        }
        return parsed
    }

    fun parse(raw: String?): Set<String> {
        if (raw.isNullOrEmpty()) return setOf()

        val entries = raw.split(',').map { it.trim() }
        requireRequest(entries.all { it.isNotEmpty() }) {
            "excludedConsumerNames must not contain blank entries"
        }

        val result = entries.toSet()
        requireRequest(result.size <= MAX_EXCLUDED_CONSUMER_NAMES) {
            "excludedConsumerNames cannot exceed $MAX_EXCLUDED_CONSUMER_NAMES entries"
        }

        return result
    }
}
