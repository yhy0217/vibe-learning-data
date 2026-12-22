package com.faire.misk.logging

import com.faire.core.logging.ExceptionMetadataExtractor
import com.faire.core.logging.LogMetadataEnhancer
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.addCommonMetadata

class FaireMiskLogMetadataEnhancer : LogMetadataEnhancer {
    override fun enhanceMetadata(
        originalMetadata: Map<String, Any>?,
        throwable: Throwable?,
        source: String,
        productArea: ProductAreaTagProvider?,
    ): MutableMap<String, Any> {
        val metadata = mutableMapOf<String, Any>()
        if (originalMetadata != null) {
            metadata.putAll(originalMetadata)
        }

        addCommonMetadata(metadata, source, productArea)

        if (throwable != null) {
            metadata.putIfAbsent(LogMetadataKeys.EXCEPTION, ExceptionMetadataExtractor.extractLoggingMetadata(throwable))
        }

        return metadata
    }
}
