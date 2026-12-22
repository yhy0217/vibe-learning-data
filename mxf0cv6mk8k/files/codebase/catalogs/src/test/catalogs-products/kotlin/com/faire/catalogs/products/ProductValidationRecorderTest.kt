package com.faire.catalogs.products

import com.faire.api.ApiException
import com.faire.api.isIllegalStateException
import com.faire.catalogs.products.metrics.ProductValidationBadRequestMetric
import com.faire.catalogs.products.metrics.ProductValidationErrorMetric
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.LifecycleState
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Operation
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.ValidationPhase
import com.faire.catalogs.products.metrics.ProductValidationMetric
import com.faire.catalogs.products.metrics.ProductValidationMetric.Labels
import com.faire.catalogs.products.metrics.ProductValidationMetric.Result
import com.faire.catalogs.products.service.ProductValidationRecorder
import com.faire.catalogs.products.service.ProductValidationRecorder.PostUpdateValidationSnapshot
import com.faire.catalogs.products.service.ProductValidationRecorder.VALIDATION_FAILED_LOG_MESSAGE
import com.faire.catalogs.products.service.ProductValidationRecorder.ValidationLogSink
import com.faire.catalogs.products.validation.service.ProductValidationResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.CreatedWith.CREATED_WITH_UNKNOWN
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.CancellationException
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

private const val SENSITIVE_MESSAGE = "must specify wholesalePrice for secret-sku-123"
private val BRAND_PORTAL_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
)
private val SHOPIFY_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
)

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ExtendWith(TestMetricsExtension::class)
internal class ProductValidationRecorderTest {

    @Test
    fun `records deduplicated failure metrics and structured log with scalar identifiers without raw messages`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val firstError = ProductValidationException(type = NAME_IS_MISSING, debugMessage = "secret product payload")
        val secondError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val duplicateSecond = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val badRequest = ApiException.badRequest(SENSITIVE_MESSAGE)
        val validationResult = ProductValidationResult(
            validationErrors = listOf(firstError, secondError, duplicateSecond),
            badRequestExceptions = listOf(badRequest),
            orderedErrors = listOf(firstError, secondError, badRequest, duplicateSecond),
        )
        val logSink = FakeValidationLogSink()

        ProductValidationRecorder.record(
            operation = Operation.UPDATE,
            validationPhase = ValidationPhase.PRE_UPDATE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            brandToken = brandToken,
            productToken = productToken,
            productCreationSource = SHOPIFY_SOURCE,
            validationResult = validationResult,
            logSink = logSink,
        )

        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.PUBLISHED,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                Labels.RESULT withValue Result.INVALID,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)

        assertThatMetric(ProductValidationErrorMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.PUBLISHED,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ProductValidationErrorMetric.Labels.ERROR_TYPE withValue NAME_IS_MISSING,
            )
            .hasCountOf(1)
        assertThatMetric(ProductValidationErrorMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.PUBLISHED,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
                ProductValidationErrorMetric.Labels.ERROR_TYPE withValue GTIN_INCORRECT_LENGTH,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).hasSize(2)

        assertThatMetric(ProductValidationBadRequestMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.PUBLISHED,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).hasSize(1)

        assertThat(logSink.entries).hasSize(1)
        with(logSink.entries.single()) {
            assertThat(message).isEqualTo(VALIDATION_FAILED_LOG_MESSAGE)
            assertThat(metadata).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    LogMetadataKeys.BRAND_TOKEN to brandToken.id,
                    LogMetadataKeys.PRODUCT_TOKEN to productToken.id,
                    CustomLogDetails.key("operation") to "UPDATE",
                    CustomLogDetails.key("validation_phase") to "PRE_UPDATE",
                    CustomLogDetails.key("lifecycle_state") to "PUBLISHED",
                    CustomLogDetails.key("created_with") to "BRAND_PORTAL_IMPORT_FROM_SHOPIFY",
                    CustomLogDetails.key("error_count") to 4,
                    CustomLogDetails.key("validation_error_count") to 3,
                    CustomLogDetails.key("bad_request_count") to 1,
                    CustomLogDetails.key("primary_error_type") to "NAME_IS_MISSING",
                    CustomLogDetails.key("error_types") to listOf(
                        "NAME_IS_MISSING",
                        "GTIN_INCORRECT_LENGTH",
                        "BAD_REQUEST",
                    ),
                    CustomLogDetails.key("has_multiple_errors") to true,
                ),
            )
        }
    }

    @Test
    fun `records bad-request-only failure with default CREATED_WITH_UNKNOWN and omits absent tokens in log`() {
        val badRequest = ApiException.badRequest(SENSITIVE_MESSAGE)
        val logSink = FakeValidationLogSink()

        ProductValidationRecorder.record(
            operation = Operation.UPDATE,
            validationPhase = ValidationPhase.PRE_UPDATE,
            lifecycleState = null,
            brandToken = null,
            productToken = null,
            productCreationSource = null,
            validationResult = ProductValidationResult(
                validationErrors = listOf(),
                badRequestExceptions = listOf(badRequest),
                orderedErrors = listOf(badRequest),
            ),
            logSink = logSink,
        )

        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.UNSPECIFIED,
                SharedLabels.CREATED_WITH withValue CREATED_WITH_UNKNOWN,
                Labels.RESULT withValue Result.INVALID,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).isNullOrEmpty()
        assertThatMetric(ProductValidationBadRequestMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.UNSPECIFIED,
                SharedLabels.CREATED_WITH withValue CREATED_WITH_UNKNOWN,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).hasSize(1)

        assertThat(logSink.entries).hasSize(1)
        with(logSink.entries.single()) {
            assertThat(message).isEqualTo(VALIDATION_FAILED_LOG_MESSAGE)
            assertThat(metadata).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    CustomLogDetails.key("operation") to "UPDATE",
                    CustomLogDetails.key("validation_phase") to "PRE_UPDATE",
                    CustomLogDetails.key("lifecycle_state") to "UNSPECIFIED",
                    CustomLogDetails.key("created_with") to "CREATED_WITH_UNKNOWN",
                    CustomLogDetails.key("error_count") to 1,
                    CustomLogDetails.key("validation_error_count") to 0,
                    CustomLogDetails.key("bad_request_count") to 1,
                    CustomLogDetails.key("primary_error_type") to "BAD_REQUEST",
                    CustomLogDetails.key("error_types") to listOf("BAD_REQUEST"),
                    CustomLogDetails.key("has_multiple_errors") to false,
                ),
            )
        }
    }

    @Test
    fun `records single valid pass without breakdown counters or failure log`() {
        val logSink = FakeValidationLogSink()

        ProductValidationRecorder.record(
            operation = Operation.CREATE,
            validationPhase = ValidationPhase.PRE_CREATE,
            lifecycleState = Product.LifecycleState.DRAFT,
            brandToken = Token.generate(),
            productToken = null,
            productCreationSource = BRAND_PORTAL_SOURCE,
            validationResult = ProductValidationResult.EMPTY,
            logSink = logSink,
        )

        assertThat(logSink.entries).isEmpty()
        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.CREATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.PRE_CREATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.DRAFT,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_SINGLE_PRODUCT,
                Labels.RESULT withValue Result.VALID,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).isNullOrEmpty()
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }

    @Test
    fun `emits post-update validation metrics once outside transaction retries`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val logSink = FakeValidationLogSink()
        var attempts = 0
        val retryingTransactor = FakeRetryingTransactor(retryOnceOnIllegalState = true)

        val outcome = ProductValidationRecorder.runTransactionWithPostUpdateRecording(
            transactor = retryingTransactor,
            operation = Operation.UPDATE,
            productCreationSource = BRAND_PORTAL_SOURCE,
            logSink = logSink,
        ) { _, capturePostUpdateSnapshot ->
            attempts++
            capturePostUpdateSnapshot(
                PostUpdateValidationSnapshot(
                    lifecycleState = Product.LifecycleState.DRAFT,
                    brandToken = brandToken,
                    productToken = productToken,
                    validationResult = ProductValidationResult.EMPTY,
                ),
            )
            if (attempts == 1) {
                throw IllegalStateException("retryable commit conflict")
            }
            "committed"
        }

        assertThat(outcome).isEqualTo("committed")
        assertThat(attempts).isEqualTo(2)
        assertThat(logSink.entries).isEmpty()
        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.POST_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.DRAFT,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_SINGLE_PRODUCT,
                Labels.RESULT withValue Result.VALID,
            )
            .hasCountOf(1)
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)
    }

    @Test
    fun `clears stale post-update snapshot when a retry takes an early return without validating`() {
        val logSink = FakeValidationLogSink()
        var attempts = 0

        val outcome = ProductValidationRecorder.runTransactionWithPostUpdateRecording(
            transactor = FakeRetryingTransactor(retryOnceOnIllegalState = true),
            operation = Operation.UPDATE,
            productCreationSource = BRAND_PORTAL_SOURCE,
            logSink = logSink,
        ) { _, capturePostUpdateSnapshot ->
            attempts++
            if (attempts == 1) {
                capturePostUpdateSnapshot(
                    PostUpdateValidationSnapshot(
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        brandToken = Token.generate(),
                        productToken = Token.generate(),
                        validationResult = ProductValidationResult.EMPTY,
                    ),
                )
                throw IllegalStateException("retryable commit conflict")
            }
            "early-return-on-retry"
        }

        assertThat(outcome).isEqualTo("early-return-on-retry")
        assertThat(attempts).isEqualTo(2)
        assertNoValidationMetrics()
        assertThat(logSink.entries).isEmpty()
    }

    @Test
    fun `does not emit post-update metrics when transaction fails after validation for a non-validation exception`() {
        val logSink = FakeValidationLogSink()

        assertThatThrownBy {
            ProductValidationRecorder.runTransactionWithPostUpdateRecording(
                transactor = FakeRetryingTransactor(),
                operation = Operation.UPDATE,
                productCreationSource = BRAND_PORTAL_SOURCE,
                logSink = logSink,
            ) { _, capturePostUpdateSnapshot ->
                capturePostUpdateSnapshot(
                    PostUpdateValidationSnapshot(
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        brandToken = Token.generate(),
                        productToken = Token.generate(),
                        validationResult = ProductValidationResult.EMPTY,
                    ),
                )
                throw IllegalStateException("downstream prepack or commit error")
            }
        }.isIllegalStateException("downstream prepack or commit error")

        assertNoValidationMetrics()
        assertThat(logSink.entries).isEmpty()
    }

    @Test
    fun `returns committed result when post-update recording throws after success`() {
        mockkObject(ProductValidationMetric)
        try {
            every { ProductValidationMetric.increment(*anyVararg()) } throws IllegalStateException("telemetry unavailable")

            val outcome = ProductValidationRecorder.runTransactionWithPostUpdateRecording(
                transactor = FakeRetryingTransactor(),
                operation = Operation.UPDATE,
                productCreationSource = BRAND_PORTAL_SOURCE,
            ) { _, capturePostUpdateSnapshot ->
                capturePostUpdateSnapshot(
                    PostUpdateValidationSnapshot(
                        lifecycleState = Product.LifecycleState.DRAFT,
                        brandToken = Token.generate(),
                        productToken = Token.generate(),
                        validationResult = ProductValidationResult.EMPTY,
                    ),
                )
                "committed"
            }

            assertThat(outcome).isEqualTo("committed")
        } finally {
            unmockkObject(ProductValidationMetric)
        }
    }

    @Test
    fun `preserves original validation exception and suppressed errors when post-update recording throws`() {
        val primaryError = ProductValidationException(type = NAME_IS_MISSING)
        val secondaryError = ProductValidationException(type = GTIN_INCORRECT_LENGTH)
        val validationResult = ProductValidationResult(
            validationErrors = listOf(primaryError, secondaryError),
            badRequestExceptions = listOf(),
            orderedErrors = listOf(primaryError, secondaryError),
        )

        val thrown = assertThrows<ProductValidationException> {
            ProductValidationRecorder.runTransactionWithPostUpdateRecording(
                transactor = FakeRetryingTransactor(),
                operation = Operation.UPDATE,
                productCreationSource = BRAND_PORTAL_SOURCE,
                logSink = ValidationLogSink { _, _ -> throw IllegalStateException("sink unavailable") },
            ) { _, capturePostUpdateSnapshot ->
                capturePostUpdateSnapshot(
                    PostUpdateValidationSnapshot(
                        lifecycleState = Product.LifecycleState.DRAFT,
                        brandToken = Token.generate(),
                        productToken = Token.generate(),
                        validationResult = validationResult,
                    ),
                )
                validationResult.throwIfErrors()
            }
        }

        assertThat(thrown).isSameAs(primaryError)
        assertThat(thrown.suppressed).containsExactly(secondaryError)
        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue Operation.UPDATE,
                SharedLabels.VALIDATION_PHASE withValue ValidationPhase.POST_UPDATE,
                SharedLabels.LIFECYCLE_STATE withValue LifecycleState.DRAFT,
                SharedLabels.CREATED_WITH withValue BRAND_PORTAL_SINGLE_PRODUCT,
                Labels.RESULT withValue Result.INVALID,
            )
            .hasCountOf(1)
    }

    @Test
    fun `propagates cancellation and fatal throwables from best-effort recording`() {
        val error = ProductValidationException(type = NAME_IS_MISSING)
        val validationResult = ProductValidationResult(
            validationErrors = listOf(error),
            badRequestExceptions = listOf(),
            orderedErrors = listOf(error),
        )

        assertThatThrownBy {
            ProductValidationRecorder.recordBestEffort(
                operation = Operation.CREATE,
                validationPhase = ValidationPhase.PRE_CREATE,
                lifecycleState = Product.LifecycleState.DRAFT,
                brandToken = Token.generate(),
                productToken = null,
                productCreationSource = BRAND_PORTAL_SOURCE,
                validationResult = validationResult,
                logSink = ValidationLogSink { _, _ -> throw CancellationException("cancelled") },
            )
        }.isInstanceOf(CancellationException::class.java)

        assertThatThrownBy {
            ProductValidationRecorder.recordBestEffort(
                operation = Operation.CREATE,
                validationPhase = ValidationPhase.PRE_CREATE,
                lifecycleState = Product.LifecycleState.DRAFT,
                brandToken = Token.generate(),
                productToken = null,
                productCreationSource = BRAND_PORTAL_SOURCE,
                validationResult = validationResult,
                logSink = ValidationLogSink { _, _ -> throw AssertionError("fatal") },
            )
        }.isInstanceOf(AssertionError::class.java)
    }

    @ParameterizedTest
    @EnumSource(Product.LifecycleState::class)
    fun `maps every Product LifecycleState to bounded metric lifecycle state`(input: Product.LifecycleState) {
        val expected = when (input) {
            Product.LifecycleState.DRAFT -> LifecycleState.DRAFT
            Product.LifecycleState.PUBLISHED -> LifecycleState.PUBLISHED
            Product.LifecycleState.UNPUBLISHED -> LifecycleState.UNPUBLISHED
            Product.LifecycleState.SOFT_DELETED -> LifecycleState.SOFT_DELETED
        }

        assertThat(LifecycleState.from(input)).isEqualTo(expected)
    }

    @Test
    fun `maps null Product LifecycleState to UNSPECIFIED`() {
        assertThat(LifecycleState.from(null)).isEqualTo(LifecycleState.UNSPECIFIED)
    }

    private fun assertNoValidationMetrics() {
        assertThat(RecordedMetrics[ProductValidationMetric.name]).isNullOrEmpty()
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).isNullOrEmpty()
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }

    private data class RecordedLog(
        val message: String,
        val metadata: Map<String, Any>,
    )

    private class FakeValidationLogSink : ValidationLogSink {
        val entries: MutableList<RecordedLog> = mutableListOf()

        override fun info(messageSupplier: () -> String, metadataSupplier: () -> Map<String, Any>) {
            entries.add(RecordedLog(message = messageSupplier(), metadata = metadataSupplier()))
        }
    }
}
