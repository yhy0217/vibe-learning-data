@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.fulfillment.backfills

import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CREDENTIALS
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.backfills.FulfillmentResyncBrandProductsBackfill.Params
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentResyncBrandProductsBackfillUnitTest {
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)
    private val transactor = mockk<Transactor>()

    private val publishedJobs: MutableList<FulfillmentResyncBrandProductsJob> = mutableListOf()

    private lateinit var backfill: FulfillmentResyncBrandProductsBackfill

    @BeforeEach
    fun setup() {
        every { transactor.callPrimaryReadOnly(any(), any<KReadOnlySessionCall<Any>>()) } answers {
            val block = secondArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }

        mockkObject(FulfillmentCredentialsQueries)

        every { jobPublisher.publish(any<FulfillmentResyncBrandProductsJob>()) } answers {
            publishedJobs += firstArg<FulfillmentResyncBrandProductsJob>()
        }

        backfill = FulfillmentResyncBrandProductsBackfill(
            jobPublisher = jobPublisher,
            transactor = transactor,
        )
    }

    @AfterEach
    fun tearDown() {
        publishedJobs.clear()
        unmockkObject(FulfillmentCredentialsQueries)
    }

    @Test
    fun `backfillCriteria rejects empty brand tokens param`() {
        assertThatThrownBy { backfill.backfillCriteria(mockk(relaxed = true), buildConfig(Params(brandTokens = ""))) }
            .hasMessageContaining("brandTokens must contain at least one brand token")
    }

    @Test
    fun `backfillCriteria rejects malformed brand tokens`() {
        assertThatThrownBy {
            backfill.backfillCriteria(mockk(relaxed = true), buildConfig(Params(brandTokens = "not-a-valid-brand-token")))
        }.hasMessageContaining("invalid brand token")
    }

    @Test
    fun `fulfillmentVendor defaults to SHIPBOB when blank or unset`() {
        assertThat(Params(brandTokens = "b_abc").fulfillmentVendor()).isEqualTo(FulfillmentVendor.SHIPBOB)
        assertThat(Params(brandTokens = "b_abc", fulfillmentVendor = "").fulfillmentVendor())
            .isEqualTo(FulfillmentVendor.SHIPBOB)
        assertThat(Params(brandTokens = "b_abc", fulfillmentVendor = " ").fulfillmentVendor())
            .isEqualTo(FulfillmentVendor.SHIPBOB)
    }

    @Test
    fun `runBatch in dry run mode publishes nothing`() {
        val brandA = Token.generate<BRAND>()
        val keys = listOf(Token.generate<FULFILLMENT_CREDENTIALS>())
        every { FulfillmentCredentialsQueries.listBrandAndVendorByTokens(any(), keys.toSet()) } returns listOf(
            brandA to FulfillmentVendor.SHIPBOB,
        )

        backfill.runBatch(keys, buildConfig(Params(brandTokens = brandA.id), dryRun = true))

        assertThat(publishedJobs).isEmpty()
        verify(exactly = 0) { jobPublisher.publish(any<FulfillmentResyncBrandProductsJob>()) }
    }

    @Test
    fun `runBatch publishes with the vendor from each projected credential, not the param`() {
        val brandA = Token.generate<BRAND>()
        val keys = listOf(Token.generate<FULFILLMENT_CREDENTIALS>())
        every { FulfillmentCredentialsQueries.listBrandAndVendorByTokens(any(), keys.toSet()) } returns listOf(
            brandA to FulfillmentVendor.SHIPBOB,
        )

        backfill.runBatch(keys, buildConfig(Params(brandTokens = brandA.id), dryRun = false))

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
    }

    private fun buildConfig(params: Params, dryRun: Boolean = true): BackfillConfig<Params> = BackfillConfig(
        parameters = params,
        parametersMap = mapOf(),
        dryRun = dryRun,
        backfillId = "test-backfill",
    )
}
