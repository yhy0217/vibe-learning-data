package com.faire.layout.retailer_assistant

import com.faire.proto.data.Int64Range

internal object RetailerAssistantInt64Ranges {
    fun fromBounds(lowerBound: Long?, upperBound: Long?): Int64Range? {
        val lower = lowerBound ?: upperBound ?: return null
        val upper = upperBound ?: lowerBound ?: return null
        return Int64Range(lowerBound = minOf(lower, upper), upperBound = maxOf(lower, upper))
    }

    fun single(value: Long?): Int64Range? {
        return value?.let { Int64Range(lowerBound = it, upperBound = it) }
    }
}
