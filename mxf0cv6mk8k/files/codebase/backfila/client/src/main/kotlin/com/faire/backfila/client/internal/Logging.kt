package com.faire.backfila.client.internal

import app.cash.backfila.client.Backfill
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.tracing.operation
import io.opentracing.Span
import io.opentracing.Tracer
import kotlin.reflect.full.findAnnotation

inline fun <R> traceBackfillOperation(
    tracer: Tracer,
    backfill: Backfill,
    name: String,
    id: String? = null,
    isRootOperation: Boolean = false,
    block: (Span) -> R,
): R {
    val productArea = backfill::class.findAnnotation<TagProductArea>()?.area
    val rootOperationId = name + id?.let { "::$id" }
    // Set rop on the request span and log, too, for easier correlation.
    tracer.activeSpan()?.apply {
        setTag(LoggingMdc.ROOT_OPERATION_ID_KEY, rootOperationId)
    }
    return LoggingMdc.operation(
        tracer,
        operation = LoggingMdc.OPT_BACKFILL,
        resource = name,
        rootOperationId = rootOperationId,
        productArea = productArea?.let { ProductAreaTagProvider.of(it) },
        isRootOperation = isRootOperation,
        code = block,
    )
}
