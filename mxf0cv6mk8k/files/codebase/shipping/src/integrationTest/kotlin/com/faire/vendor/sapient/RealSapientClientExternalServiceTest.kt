package com.faire.vendor.sapient

import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.ROYAL_MAIL
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.sapient.api.SapientClient
import com.faire.vendor.sapient.modules.SapientModule
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * Fake Royalmail tracking code provided by Intersoft Sapient.
 * https://api.intersoftsapient.net/docs/v4/api/index.html#tag/Trackings/paths/~1v4~1trackings/post
 */
private const val FAKE_ROYALMAIL_TRACKING_CODE = "TT000000005GB"

/**
 * Integration test for the real [SapientClient] that interacts with the external Sapient service.
 *
 * Unlike `RealSapientClientTest`, which is backed by `FakeSapientServiceApi`, this test overrides
 * `FakeSapientModule` back to the real [SapientModule] and swaps the fake OkHttp client for the real
 * [OkHttpClientModule], so requests leave the process and hit Sapient.
 *
 * This test requires manual setup for Sapient credentials in the BackendConfigKey:
 *  - SAPIENT_CLIENT_ID
 *  - SAPIENT_CLIENT_SECRET
 *
 * Values for Sapient credentials can be found in One Password: Sapient Service API Credential - Basic Auth
 *
 * Instructions for running the tests:
 * - For test with post-fix "with incorrect auth info"
 *  - Set the Sapient credentials in the BackendConfigKey to empty/incorrect values (default is empty)
 * - For test with post-fix "with correct auth info" or other tests
 *  - Set the Sapient credentials in the BackendConfigKey to correct values from One Password
 * - Make sure the values for the Sapient credentials in BackendConfigKey are reset to the original default values
 *   (empty string) after running the tests
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SAPIENT)
@Disabled("Interacts with external Sapient service")
internal class RealSapientClientExternalServiceTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(SapientModule)
            }
        },
    ) {}

    @Inject
    private lateinit var sapientClient: SapientClient

    @Test
    fun `fail to authenticate and create tracker with incorrect auth info`() {
        val shipmentTracker = sapientClient.createTracker(FAKE_ROYALMAIL_TRACKING_CODE)

        assertThat(shipmentTracker).isNull()
    }

    @Test
    fun `can successfully authenticate and create tracker with correct auth info`() {
        val shipmentTracker = sapientClient.createTracker(FAKE_ROYALMAIL_TRACKING_CODE)

        with(shipmentTracker!!) {
            assertThat(trackingCode).isEqualTo(FAKE_ROYALMAIL_TRACKING_CODE)
            assertThat(carrier).isEqualTo(ROYAL_MAIL)
            assertThat(vendorShipmentId).isNotNull()
        }
    }
}
