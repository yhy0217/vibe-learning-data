package com.faire.fulfillment.backfills

import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CREDENTIALS
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.fulfillment.backfills.FulfillmentInboundShipmentBackfill.Params
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INVALID_BRAND_TOKEN = "not-a-valid-brand-token"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentBackfillUnitTest {
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val clock = TestClock()
    private val publishedJobs = mutableListOf<FulfillmentEnqueueBackfillInboundShipmentsJob>()
    private val backfill = FulfillmentInboundShipmentBackfill(
        jobPublisher = jobPublisher,
        transactor = transactor,
        clock = clock,
    )

    @BeforeEach
    fun setUp() {
        every { transactor.callPrimaryReadOnly(any(), any<KReadOnlySessionCall<Any>>()) } answers {
            val block = secondArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }
        mockkObject(FulfillmentCredentialsQueries)
        every { jobPublisher.publish(any<FulfillmentEnqueueBackfillInboundShipmentsJob>()) } answers {
            publishedJobs += firstArg<FulfillmentEnqueueBackfillInboundShipmentsJob>()
        }
    }

    @AfterEach
    fun tearDown() {
        publishedJobs.clear()
        unmockkObject(FulfillmentCredentialsQueries)
    }

    @Test
    fun `backfillCriteria rejects empty brand tokens and allLinkedBrands`() {
        assertThatThrownBy { backfill.backfillCriteria(mockk(relaxed = true), buildConfig(Params())) }
            .isIllegalArgumentException(FulfillmentInboundShipmentBackfill.SELECTION_REQUIRED_MESSAGE)
    }

    @Test
    fun `backfillCriteria rejects brand tokens together with allLinkedBrands`() {
        assertThatThrownBy {
            backfill.backfillCriteria(
                mockk(relaxed = true),
                buildConfig(Params(brandTokens = Token.generate<BRAND>().id, allLinkedBrands = true)),
            )
        }.isIllegalArgumentException(FulfillmentInboundShipmentBackfill.SELECTION_REQUIRED_MESSAGE)
    }

    @Test
    fun `backfillCriteria rejects malformed brand tokens`() {
        assertThatThrownBy {
            backfill.backfillCriteria(
                mockk(relaxed = true),
                buildConfig(Params(brandTokens = INVALID_BRAND_TOKEN)),
            )
        }.isIllegalArgumentException("invalid brand token: $INVALID_BRAND_TOKEN")
    }

    @Test
    fun `runBatch in dry run mode publishes nothing`() {
        val brandToken = Token.generate<BRAND>()
        val keys = listOf(Token.generate<FULFILLMENT_CREDENTIALS>())
        every { FulfillmentCredentialsQueries.listBrandAndVendorByTokens(any(), keys.toSet()) } returns listOf(
            brandToken to FulfillmentVendor.SHIPBOB,
        )

        backfill.runBatch(keys, buildConfig(Params(brandTokens = brandToken.id), dryRun = true))

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `runBatch publishes one enqueue job per distinct brand`() {
        val brandToken = Token.generate<BRAND>()
        val keys = listOf(
            Token.generate<FULFILLMENT_CREDENTIALS>(),
            Token.generate<FULFILLMENT_CREDENTIALS>(),
        )
        every { FulfillmentCredentialsQueries.listBrandAndVendorByTokens(any(), keys.toSet()) } returns listOf(
            brandToken to FulfillmentVendor.SHIPBOB,
            brandToken to FulfillmentVendor.SHIPBOB,
        )

        backfill.runBatch(keys, buildConfig(Params(brandTokens = brandToken.id), dryRun = false))

        assertThat(publishedJobs.single()).isEqualTo(
            FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandToken),
        )
    }

    @Test
    fun `runBatch still publishes brands that reload and does not fail the batch when some keys are missing`() {
        val brandToken = Token.generate<BRAND>()
        val keys = listOf(
            Token.generate<FULFILLMENT_CREDENTIALS>(),
            Token.generate<FULFILLMENT_CREDENTIALS>(),
        )
        every { FulfillmentCredentialsQueries.listBrandAndVendorByTokens(any(), keys.toSet()) } returns listOf(
            brandToken to FulfillmentVendor.SHIPBOB,
        )

        backfill.runBatch(keys, buildConfig(Params(brandTokens = brandToken.id), dryRun = false))

        assertThat(publishedJobs.single()).isEqualTo(
            FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandToken),
        )
    }

    private fun buildConfig(params: Params, dryRun: Boolean = true): BackfillConfig<Params> = BackfillConfig(
        parameters = params,
        parametersMap = mapOf(),
        dryRun = dryRun,
        backfillId = "test-backfill",
    )
}
