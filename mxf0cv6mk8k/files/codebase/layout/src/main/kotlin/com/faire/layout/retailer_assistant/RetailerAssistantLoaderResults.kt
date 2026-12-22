package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.AI_TOOLS))

/**
 * Fails open on a time-bounded loader: a timed-out or failed [Result] reads as unknown, so its fields stay unset,
 * and is recorded on [RetailerAssistantLoaderUnavailableMetric].
 */
internal object RetailerAssistantLoaderResults {
    fun <T> getOrRecordUnavailable(result: Result<T>, loader: Loader): T? {
        return result.getOrElse { failure ->
            recordUnavailable(loader, failure)
            null
        }
    }

    fun recordIfUnavailable(result: Result<*>, loader: Loader): Boolean {
        val failure = result.exceptionOrNull() ?: return false
        recordUnavailable(loader, failure)
        return true
    }

    fun <K, V> getOrRecordIncompleteBatch(result: Result<Map<K, V>>, loader: Loader, expectedKeys: Set<K>): Map<K, V>? {
        val entries = getOrRecordUnavailable(result, loader) ?: return null
        if (!entries.keys.containsAll(expectedKeys)) {
            recordUnavailable(loader, failure = null)
        }
        return entries
    }

    private fun recordUnavailable(loader: Loader, failure: Throwable?) {
        val reason = if (failure is RuntimeTimeoutException) Reason.TIMEOUT else Reason.FAILURE
        RetailerAssistantLoaderUnavailableMetric.increment(LOADER withValue loader, REASON withValue reason)
        slowLogger.warn(
            key = "retailer-assistant-${loader.name.lowercase().replace('_', '-')}-unavailable",
            throwable = failure,
            messageSupplier = {
                if (failure == null) {
                    "Retailer assistant ${loader.name} loader returned an incomplete batch"
                } else {
                    "Retailer assistant ${loader.name} loader unavailable: $reason"
                }
            },
        )
    }
}
