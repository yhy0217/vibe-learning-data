package com.faire.fulfillment.jobs

import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentDeactivateVendorVariantJobHandlerUnitTest {
    private val globalLock = mockk<GlobalLock>(relaxed = true)
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>(relaxed = true)
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val handler = FulfillmentDeactivateVendorVariantJobHandler(
        globalLock = globalLock,
        fulfillmentVendorClient = fulfillmentVendorClient,
        fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
    )

    private val job = FulfillmentDeactivateVendorVariantJob(
        brandToken = Token.generate(),
        productToken = Token.generate(),
        productOptionToken = Token.generate(),
    )

    @BeforeEach
    fun setUp() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns true
        lockIsExecuted()
    }

    @Test
    fun `returns done when PRODUCT_SYNC is enabled and lock acquired`() {
        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(result.retry).isFalse()
    }

    @Test
    fun `returns skip when PRODUCT_SYNC is disabled`() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns false

        val result = handler.handle(job)

        assertThat(result.message).contains("PRODUCT_SYNC not enabled for brand")
    }

    @Test
    fun `returns done without retry on VariantHasInventory (terminal)`() {
        every {
            fulfillmentVendorClient.deactivateVendorVariant(any(), any(), any(), any(), any())
        } throws FulfillmentVendorClientException.VariantHasInventory("variant has inventory on hand")

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(result.retry).isFalse()
    }

    @Test
    fun `unclassified exceptions propagate out of the handler`() {
        every {
            fulfillmentVendorClient.deactivateVendorVariant(any(), any(), any(), any(), any())
        } throws RuntimeException("boom")

        val result = runCatching { handler.handle(job) }

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun `returns tryLater when product sync lock is not acquired`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } returns GlobalLock.RunResult.CouldNotLock(0)

        val result = handler.handle(job)

        assertThat(result.retry).isTrue()
        assertThat(result.minRetryDelaySeconds).isEqualTo(2)
    }

    private fun lockIsExecuted() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            val code = lastArg<() -> Any?>()
            GlobalLock.RunResult.Executed(code(), 0)
        }
    }
}
