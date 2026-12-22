package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.EnumSource.Mode.EXCLUDE

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ImageSyncFailureResolverTest {
    private val productToken = Token.generate<PRODUCT>()
    private val errorMessage = "Failed to sync product [$productToken] images with Faire due to non-transient error."

    @ParameterizedTest
    @EnumSource(value = ApiFailureReason::class, names = ["BAD_REQUEST", "UNPROCESSABLE_ENTITY", "NOT_FOUND"])
    fun `skips the run when the product is rejected`(reason: ApiFailureReason) {
        with(resolveFor(reason)) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(
                "Skipping image sync for product $productToken due to non-retryable failure ($reason): $errorMessage",
            )
        }
    }

    @ParameterizedTest
    @EnumSource(
        value = ApiFailureReason::class,
        names = ["BAD_REQUEST", "UNPROCESSABLE_ENTITY", "NOT_FOUND"],
        mode = EXCLUDE,
    )
    fun `aborts the run for every other failure reason`(reason: ApiFailureReason) {
        with(resolveFor(reason)) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(errorMessage)
        }
    }

    @Test
    fun `aborts a bare INVALID_ARGUMENT because catalogs refused the request, not the product`() {
        val jobRun = resolveFor(ApiFailureReason.BAD_REQUEST, serviceErrorCode = "INVALID_ARGUMENT")

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(errorMessage)
        }
    }

    @Test
    fun `skips an INVALID_ARGUMENT that names the offending product field`() {
        val jobRun = resolveFor(
            ApiFailureReason.BAD_REQUEST,
            fieldName = "images",
            serviceErrorCode = "INVALID_ARGUMENT",
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }

    @Test
    fun `skips a product-level rejection that carries a non-INVALID_ARGUMENT status type`() {
        val jobRun = resolveFor(ApiFailureReason.BAD_REQUEST, serviceErrorCode = "FAILED_PRECONDITION")

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }

    private fun resolveFor(
        reason: ApiFailureReason,
        fieldName: String? = null,
        serviceErrorCode: String? = null,
    ): JobRun = ImageSyncFailureResolver.resolve(
        faireProductToken = productToken,
        error = UpdateProductResult.Error(
            message = errorMessage,
            exception = ApiFailureException(
                ApiFailure(reason = reason, fieldName = fieldName, serviceErrorCode = serviceErrorCode),
            ),
        ),
    )
}
