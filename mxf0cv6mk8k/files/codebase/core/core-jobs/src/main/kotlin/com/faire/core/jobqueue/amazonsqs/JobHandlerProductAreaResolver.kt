package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobHandler
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.functions

private val logger = Logger.getLogger(ProductArea.JOBS)
private val slowLogger = SlowLogger(logger)

private const val MULTIPLE_HANDLE_PRODUCT_AREAS_KEY = "multiple-handle-product-areas"

internal object JobHandlerProductAreaResolver {
    fun resolve(jobHandlerKlass: KClass<*>): ProductArea {
        val handleMethodName = JobHandler<*>::handle.name
        val handleProductAreas = jobHandlerKlass.functions
            .asSequence()
            .filter { it.name == handleMethodName }
            .mapNotNull { it.findAnnotation<TagProductArea>()?.area }
            .distinct()
            .toList()

        if (handleProductAreas.size > 1) {
            slowLogger.error(
                MULTIPLE_HANDLE_PRODUCT_AREAS_KEY,
                { "Multiple @TagProductArea annotations found on handle methods" },
            ) {
                CustomLogDetails.metadata(
                    "jobHandlerClass" to jobHandlerKlass.qualifiedName.orEmpty(),
                    "productAreas" to handleProductAreas.joinToString { it.name },
                )
            }
        }

        return handleProductAreas.firstOrNull()
            ?: jobHandlerKlass.findAnnotation<TagProductArea>()?.area
            ?: error(
                "No @${TagProductArea::class.simpleName} annotation found on job handler: $jobHandlerKlass",
            )
    }
}
