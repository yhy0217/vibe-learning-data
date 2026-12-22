package com.faire.search.stream

import com.faire.events.ImpressionsRecorder.RecordedImpressionRequest

internal data class SearchProductStreamChunkContext(
    val isBrandSearchPresent: Boolean,
    val impressionRequest: RecordedImpressionRequest?,
)
