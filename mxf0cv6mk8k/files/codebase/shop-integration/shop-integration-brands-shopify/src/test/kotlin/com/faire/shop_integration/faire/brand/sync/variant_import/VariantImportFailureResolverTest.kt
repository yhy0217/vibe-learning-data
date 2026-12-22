package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.Failed
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class VariantImportFailureResolverTest {
    private val posProductId = 42L.toId<DbPosProduct>()
    private val reason = "Failed to update Faire product with imported options."

    @Test
    fun `retries a retriable failure`() {
        val jobRun = resolveFor(ApiFailureReason.NETWORK_ERROR, retriable = true)

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
    }

    @Test
    fun `skips the catalogs INVALID_ARGUMENT Bad Request envelope`() {
        val jobRun = resolveFor(
            ApiFailureReason.BAD_REQUEST,
            serviceErrorCode = "INVALID_ARGUMENT",
            failureMessage = "Bad Request",
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(
                "Skipping variant import for pos product $posProductId due to non-retryable failure " +
                    "(BAD_REQUEST): $reason",
            )
        }
    }

    @Test
    fun `skips a 400 that names the rejected product field`() {
        val jobRun = resolveFor(ApiFailureReason.BAD_REQUEST, fieldName = "variationMap")

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }

    @Test
    fun `aborts a malformed INVALID_ARGUMENT that names the request defect`() {
        val jobRun = resolveFor(
            ApiFailureReason.BAD_REQUEST,
            serviceErrorCode = "INVALID_ARGUMENT",
            failureMessage = "update mask must include options",
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(reason)
        }
    }

    @Test
    fun `aborts an unexpected catalogs 500`() {
        val jobRun = resolveFor(ApiFailureReason.UNEXPECTED_RESPONSE, serviceErrorCode = "UNKNOWN")

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(reason)
        }
    }

    private fun resolveFor(
        failureReason: ApiFailureReason,
        retriable: Boolean = false,
        fieldName: String? = null,
        serviceErrorCode: String? = null,
        failureMessage: String? = null,
    ): JobRun = VariantImportFailureResolver.resolve(
        posProductId = posProductId,
        failed = Failed(
            reason = reason,
            retriable = retriable,
            apiFailureException = ApiFailureException(
                ApiFailure(
                    reason = failureReason,
                    message = failureMessage,
                    fieldName = fieldName,
                    serviceErrorCode = serviceErrorCode,
                ),
            ),
        ),
    )
}
