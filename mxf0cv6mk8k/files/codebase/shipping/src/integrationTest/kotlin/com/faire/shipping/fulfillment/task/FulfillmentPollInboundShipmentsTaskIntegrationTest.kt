package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentPollInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentPollInboundShipmentsTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `publishes a poll job for each brand with inbound shipment sync enabled`() {
        val enabledBrandToken = onboardBrand(inboundShipmentSyncEnabled = true)
        onboardBrand(inboundShipmentSyncEnabled = false)

        taskRunner.runTask<FulfillmentPollInboundShipmentsTask>()

        assertThat(jobPublisher.publishedJobs<FulfillmentPollInboundShipmentsJob>().map { it.brandToken })
            .containsExactly(enabledBrandToken)
    }

    @Test
    fun `publishes no jobs when shipbob auth is expired`() {
        onboardBrand(
            inboundShipmentSyncEnabled = true,
            refreshTokenExpiresAt = clock.currentDateTime().minusDays(1),
        )

        taskRunner.runTask<FulfillmentPollInboundShipmentsTask>()

        assertThat(jobPublisher.publishedJobs<FulfillmentPollInboundShipmentsJob>()).isEmpty()
    }

    private fun onboardBrand(
        inboundShipmentSyncEnabled: Boolean,
        refreshTokenExpiresAt: DateTime = clock.currentDateTime().plusDays(30),
    ): Token<BRAND> {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(
            brandToken = brandToken,
            refreshTokenExpiresAt = refreshTokenExpiresAt,
        )
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.INBOUND_SHIPMENT_SYNC to inboundShipmentSyncEnabled),
        )
        return brandToken
    }
}
