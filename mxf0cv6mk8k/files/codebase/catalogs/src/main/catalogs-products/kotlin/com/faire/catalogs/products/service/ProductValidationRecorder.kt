package com.faire.catalogs.products.service

import com.faire.catalogs.products.metrics.ProductValidationBadRequestMetric
import com.faire.catalogs.products.metrics.ProductValidationErrorMetric
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.LifecycleState
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Operation
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.ValidationPhase
import com.faire.catalogs.products.metrics.ProductValidationMetric
import com.faire.catalogs.products.validation.service.ProductValidationResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product
import java.util.concurrent.CancellationException
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

private val logger = Logger.getLogger(ProductArea.PRODUCTS_PLATFORM)
private val slowLogger = SlowLogger(logger)
private const val VALIDATION_FAILED_LOG_KEY = "product-validation-failed"
private const val RECORD_FAILURE_LOG_KEY = "product-validation-record-failure"
private const val BAD_REQUEST_ERROR_TYPE = "BAD_REQUEST"

/**
 * Records bounded validation metrics and throttled structured failure logs for ProductManager validation passes,
 * ensuring post-update transaction passes emit once outside retries while keeping validation throws inside the
 * transaction.
 */
internal object ProductValidationRecorder {
    internal const val VALIDATION_FAILED_LOG_MESSAGE = "Product validation failed"

    internal fun interface ValidationLogSink {
        fun info(messageSupplier: () -> String, metadataSupplier: () -> Map<String, Any>)
    }

    private val defaultLogSink = ValidationLogSink { messageSupplier, metadataSupplier ->
        slowLogger.info(VALIDATION_FAILED_LOG_KEY, messageSupplier, metadataSupplier)
    }

    internal data class PostUpdateValidationSnapshot(
        val lifecycleState: Product.LifecycleState?,
        val brandToken: Token<BRAND>?,
        val productToken: Token<PRODUCT>?,
        val validationResult: ProductValidationResult,
    )

    fun record(
        operation: Operation,
        validationPhase: ValidationPhase,
        lifecycleState: Product.LifecycleState?,
        brandToken: Token<BRAND>?,
        productToken: Token<PRODUCT>?,
        productCreationSource: ProductCreationSource?,
        validationResult: ProductValidationResult,
        logSink: ValidationLogSink = defaultLogSink,
    ) {
        val createdWith = productCreationSource?.createdWith ?: Product.CreatedWith.CREATED_WITH_UNKNOWN
        recordMetrics(
            operation = operation,
            validationPhase = validationPhase,
            lifecycleState = lifecycleState,
            createdWith = createdWith,
            validationResult = validationResult,
        )
        if (validationResult.hasErrors) {
            logValidationFailure(
                operation = operation,
                validationPhase = validationPhase,
                lifecycleState = lifecycleState,
                brandToken = brandToken,
                productToken = productToken,
                createdWith = createdWith,
                validationResult = validationResult,
                logSink = logSink,
            )
        }
    }

    fun recordBestEffort(
        operation: Operation,
        validationPhase: ValidationPhase,
        lifecycleState: Product.LifecycleState?,
        brandToken: Token<BRAND>?,
        productToken: Token<PRODUCT>?,
        productCreationSource: ProductCreationSource?,
        validationResult: ProductValidationResult,
        logSink: ValidationLogSink = defaultLogSink,
    ) {
        try {
            record(
                operation = operation,
                validationPhase = validationPhase,
                lifecycleState = lifecycleState,
                brandToken = brandToken,
                productToken = productToken,
                productCreationSource = productCreationSource,
                validationResult = validationResult,
                logSink = logSink,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (e: Exception) {
            logRecordFailureBestEffort(operation, validationPhase, brandToken, productToken, e)
        }
    }

    fun <T> runTransactionWithPostUpdateRecording(
        transactor: Transactor,
        operation: Operation,
        productCreationSource: ProductCreationSource?,
        logSink: ValidationLogSink = defaultLogSink,
        block: (WriteSession, (PostUpdateValidationSnapshot) -> Unit) -> T,
    ): T {
        var postUpdateSnapshot: PostUpdateValidationSnapshot? = null
        val result = try {
            transactor.callPrimary { session ->
                postUpdateSnapshot = null
                block(session) { snapshot ->
                    postUpdateSnapshot = snapshot
                }
            }
        } catch (t: Throwable) {
            val snapshot = postUpdateSnapshot
            if (snapshot != null && snapshot.validationResult.orderedErrors.firstOrNull() === t) {
                recordPostUpdate(operation, productCreationSource, snapshot, logSink)
            }
            throw t
        }
        val snapshot = postUpdateSnapshot
        if (snapshot != null) {
            recordPostUpdate(operation, productCreationSource, snapshot, logSink)
        }
        return result
    }

    private fun recordPostUpdate(
        operation: Operation,
        productCreationSource: ProductCreationSource?,
        snapshot: PostUpdateValidationSnapshot,
        logSink: ValidationLogSink,
    ) {
        recordBestEffort(
            operation = operation,
            validationPhase = ValidationPhase.POST_UPDATE,
            lifecycleState = snapshot.lifecycleState,
            brandToken = snapshot.brandToken,
            productToken = snapshot.productToken,
            productCreationSource = productCreationSource,
            validationResult = snapshot.validationResult,
            logSink = logSink,
        )
    }

    private fun logRecordFailureBestEffort(
        operation: Operation,
        validationPhase: ValidationPhase,
        brandToken: Token<BRAND>?,
        productToken: Token<PRODUCT>?,
        failure: Exception,
    ) {
        try {
            slowLogger.warn(
                key = RECORD_FAILURE_LOG_KEY,
                throwable = failure,
                messageSupplier = { "Failed to record product validation telemetry" },
                metadataSupplier = {
                    buildMap {
                        if (brandToken != null) {
                            put(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
                        }
                        if (productToken != null) {
                            put(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
                        }
                        putAll(
                            CustomLogDetails.metadata(
                                "operation" to operation.name,
                                "validation_phase" to validationPhase.name,
                            ),
                        )
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (_: Exception) {
            return
        }
    }

    private fun recordMetrics(
        operation: Operation,
        validationPhase: ValidationPhase,
        lifecycleState: Product.LifecycleState?,
        createdWith: Product.CreatedWith,
        validationResult: ProductValidationResult,
    ) {
        val operationLabel = SharedLabels.OPERATION withValue operation
        val phaseLabel = SharedLabels.VALIDATION_PHASE withValue validationPhase
        val lifecycleLabel = SharedLabels.LIFECYCLE_STATE withValue LifecycleState.from(lifecycleState)
        val createdWithLabel = SharedLabels.CREATED_WITH withValue createdWith

        if (!validationResult.hasErrors) {
            ProductValidationMetric.increment(
                operationLabel,
                phaseLabel,
                lifecycleLabel,
                createdWithLabel,
                ProductValidationMetric.Labels.RESULT withValue ProductValidationMetric.Result.VALID,
            )
            return
        }

        ProductValidationMetric.increment(
            operationLabel,
            phaseLabel,
            lifecycleLabel,
            createdWithLabel,
            ProductValidationMetric.Labels.RESULT withValue ProductValidationMetric.Result.INVALID,
        )
        for (errorType in validationResult.validationErrors.map { it.type }.distinct()) {
            ProductValidationErrorMetric.increment(
                operationLabel,
                phaseLabel,
                lifecycleLabel,
                createdWithLabel,
                ProductValidationErrorMetric.Labels.ERROR_TYPE withValue errorType,
            )
        }
        if (validationResult.badRequestExceptions.isNotEmpty()) {
            ProductValidationBadRequestMetric.increment(
                operationLabel,
                phaseLabel,
                lifecycleLabel,
                createdWithLabel,
            )
        }
    }

    private fun logValidationFailure(
        operation: Operation,
        validationPhase: ValidationPhase,
        lifecycleState: Product.LifecycleState?,
        brandToken: Token<BRAND>?,
        productToken: Token<PRODUCT>?,
        createdWith: Product.CreatedWith,
        validationResult: ProductValidationResult,
        logSink: ValidationLogSink,
    ) {
        logSink.info({ VALIDATION_FAILED_LOG_MESSAGE }) {
            val errorTypes = validationResult.orderedErrors
                .map { errorTypeName(it) }
                .distinct()
            val primaryErrorType = errorTypes.first()
            buildMap {
                if (brandToken != null) {
                    put(LogMetadataKeys.BRAND_TOKEN, brandToken.id)
                }
                if (productToken != null) {
                    put(LogMetadataKeys.PRODUCT_TOKEN, productToken.id)
                }
                putAll(
                    CustomLogDetails.metadata(
                        "operation" to operation.name,
                        "validation_phase" to validationPhase.name,
                        "lifecycle_state" to LifecycleState.from(lifecycleState).name,
                        "created_with" to createdWith.name,
                        "error_count" to validationResult.orderedErrors.size,
                        "validation_error_count" to validationResult.validationErrors.size,
                        "bad_request_count" to validationResult.badRequestExceptions.size,
                        "primary_error_type" to primaryErrorType,
                        "error_types" to errorTypes,
                        "has_multiple_errors" to (validationResult.orderedErrors.size > 1),
                    ),
                )
            }
        }
    }

    private fun errorTypeName(error: RuntimeException): String {
        return when (error) {
            is ProductValidationException -> error.type.name
            else -> BAD_REQUEST_ERROR_TYPE
        }
    }
}
