package com.faire.fulfillment.backfills

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentResyncBrandProductsBackfillTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Test
    fun `wet run enqueues one resync coordinator per brand that has credentials for the vendor`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val brandWithoutCredentials = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandA)
        fulfillmentTestHelper.simulateBrandOnboarding(brandB)

        backfila.createWetRun<FulfillmentResyncBrandProductsBackfill>(
            parameters = FulfillmentResyncBrandProductsBackfill.Params(
                brandTokens = "${brandA.id},${brandB.id},${brandWithoutCredentials.id}",
                fulfillmentVendor = FulfillmentVendor.SHIPBOB.name,
            ),
        ).execute()

        val publishedJobs = jobPublisher.publishedJobs<FulfillmentResyncBrandProductsJob>()
        assertThat(publishedJobs).hasSize(2)
        assertThat(publishedJobs.map { it.brandToken }).containsExactlyInAnyOrder(brandA, brandB)
        assertThat(publishedJobs.map { it.fulfillmentVendor }).containsOnly(FulfillmentVendor.SHIPBOB)
    }
}
