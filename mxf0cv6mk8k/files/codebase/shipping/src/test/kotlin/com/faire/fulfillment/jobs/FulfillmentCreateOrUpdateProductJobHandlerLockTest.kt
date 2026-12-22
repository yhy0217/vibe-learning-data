package com.faire.fulfillment.jobs

import com.faire.cluster.lock.GlobalLock
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCreateOrUpdateProductJobHandlerLockTest {
    private val globalLock = mockk<GlobalLock>(relaxed = true)
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val randoms = TestRandoms.create(RealRandoms())
    private val handler = FulfillmentCreateOrUpdateProductJobHandler(
        globalLock = globalLock,
        fulfillmentProductUpdateService = fulfillmentProductService,
        fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        randoms = randoms,
    )

    private val job = FulfillmentCreateOrUpdateProductJob(
        brandToken = Token.generate(),
        productToken = Token.generate(),
        productOptionDetails = listOf(),
    )

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any())
        } returns true
    }

    @Test
    fun `returns done when product sync lock is acquired`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            val code = lastArg<() -> Any?>()
            GlobalLock.RunResult.Executed(code(), 0)
        }
        every {
            fulfillmentProductService.handleProductUpdates(
                brandToken = job.brandToken,
                productToken = job.productToken,
                productDetails = job.productDetails,
                productOptionDetails = job.productOptionDetails,
                fulfillmentPreferences = job.fulfillmentPreferences.orEmpty(),
            )
        } returns Unit

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(result.retry).isFalse()
    }

    @Test
    fun `returns skip when product sync is disabled`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            val code = lastArg<() -> Any?>()
            GlobalLock.RunResult.Executed(code(), 0)
        }
        every {
            fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any())
        } returns false

        val result = handler.handle(job)
        assertThat(result.message).contains("PRODUCT_SYNC not enabled for brand")
        assertThat(result.succeeded).isTrue()
        assertThat(result.retry).isFalse()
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

    @Test
    fun `returns tryLater with jittered 2-5 minute delay on ShipBob rate limit`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            val code = lastArg<() -> Any?>()
            code()
            GlobalLock.RunResult.Executed<Any?>(null, 0)
        }
        every {
            fulfillmentProductService.handleProductUpdates(any(), any(), any(), any(), any())
        } throws FulfillmentVendorClientException.RateLimited()

        val result = handler.handle(job)

        with(result) {
            assertThat(retry).isTrue()
            assertThat(minRetryDelaySeconds).isBetween(
                RateLimitedRetryScheduler.MIN_BACKOFF_SECONDS,
                RateLimitedRetryScheduler.MAX_BACKOFF_SECONDS,
            )
            assertThat(cause).isInstanceOf(FulfillmentVendorClientException.RateLimited::class.java)
        }
    }

    @Test
    fun `aborts without retry on ShipBob duplicate variant names`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            val code = lastArg<() -> Any?>()
            code()
            GlobalLock.RunResult.Executed<Any?>(null, 0)
        }
        every {
            fulfillmentProductService.handleProductUpdates(any(), any(), any(), any(), any())
        } throws FulfillmentVendorClientException.DuplicateVariantNames("variants.name: Duplicate variant names: a")

        val result = handler.handle(job)

        with(result) {
            assertThat(succeeded).isFalse()
            assertThat(retry).isFalse()
            assertThat(message).contains(job.productToken.id).contains(job.brandToken.id)
            assertThat(cause).isInstanceOf(FulfillmentVendorClientException.DuplicateVariantNames::class.java)
        }
    }
}
