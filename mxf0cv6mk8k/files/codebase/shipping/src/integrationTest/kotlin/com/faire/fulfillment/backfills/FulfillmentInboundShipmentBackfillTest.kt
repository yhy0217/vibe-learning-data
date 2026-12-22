package com.faire.fulfillment.backfills

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentBackfillTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUp() {
        jobPublisher.clearJobs<FulfillmentEnqueueBackfillInboundShipmentsJob>()
        val leftoverLinkedBrands = transactor.callPrimaryReadOnly { session ->
            FulfillmentCredentialsQueries.listBrandTokensWithValidAuth(
                session = session,
                now = clock.currentDateTime(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
        for (brandToken in leftoverLinkedBrands) {
            unlink(brandToken)
        }
    }

    @Test
    fun `wet run enqueues one backfill job for brands with valid auth`() {
        val brandWithAuth = Token.generate<BRAND>()
        val unlinkedBrand = Token.generate<BRAND>()
        val brandWithoutCredentials = Token.generate<BRAND>()
        val expiredRefreshBrand = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandWithAuth)
        fulfillmentTestHelper.simulateBrandOnboarding(unlinkedBrand)
        fulfillmentTestHelper.simulateBrandOnboarding(
            brandToken = expiredRefreshBrand,
            refreshTokenExpiresAt = clock.currentDateTime().minusDays(1),
        )
        unlink(unlinkedBrand)

        backfila.createWetRun<FulfillmentInboundShipmentBackfill>(
            parameters = FulfillmentInboundShipmentBackfill.Params(
                brandTokens = listOf(
                    brandWithAuth,
                    unlinkedBrand,
                    brandWithoutCredentials,
                    expiredRefreshBrand,
                ).joinToString(",") { it.id },
            ),
        ).execute()

        val publishedJobs = jobPublisher.publishedJobs<FulfillmentEnqueueBackfillInboundShipmentsJob>()
        assertThat(publishedJobs.single()).isEqualTo(
            FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandWithAuth),
        )
    }

    @Test
    fun `wet run with allLinkedBrands enqueues every still-linked brand`() {
        val firstBrand = Token.generate<BRAND>()
        val secondBrand = Token.generate<BRAND>()
        val unlinkedBrand = Token.generate<BRAND>()
        val expiredRefreshBrand = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(firstBrand)
        fulfillmentTestHelper.simulateBrandOnboarding(secondBrand)
        fulfillmentTestHelper.simulateBrandOnboarding(unlinkedBrand)
        fulfillmentTestHelper.simulateBrandOnboarding(
            brandToken = expiredRefreshBrand,
            refreshTokenExpiresAt = clock.currentDateTime().minusDays(1),
        )
        unlink(unlinkedBrand)

        backfila.createWetRun<FulfillmentInboundShipmentBackfill>(
            parameters = FulfillmentInboundShipmentBackfill.Params(allLinkedBrands = true),
        ).execute()

        assertThat(jobPublisher.publishedJobs<FulfillmentEnqueueBackfillInboundShipmentsJob>().map { it.brandToken })
            .containsExactlyInAnyOrder(firstBrand, secondBrand)
    }

    private fun unlink(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val credentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            credentials.unlink(clock.currentDateTime())
            session.update(credentials)
        }
    }
}
