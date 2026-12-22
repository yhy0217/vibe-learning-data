package com.faire.carts.producers

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class SessionCanPlaceOrderProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestSessionDataProviderModule())
            install(TestCapabilitiesModule)
        }
    }

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionCanPlaceOrderProducer: SessionCanPlaceOrderProducer

    @Test
    fun `returns false if no user token in session`() {
        assertThat(sessionCanPlaceOrderProducer.produce(sessionDataProvider.setLoggedOutUser())).isFalse()
    }

    @Test
    fun `returns false if user cannot place orders`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        capabilitiesClient.setUserCapabilities(sessionData.userToken!!, setOf())
        assertThat(sessionCanPlaceOrderProducer.produce(sessionData)).isFalse()
    }

    @Test
    fun `returns true if user can place orders`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        capabilitiesClient.setUserCapabilities(sessionData.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))
        assertThat(sessionCanPlaceOrderProducer.produce(sessionData)).isTrue()
    }

    @Test
    fun `returns true if retailer does not have access to capabilities`() {
        val sessionData = sessionDataProvider.setRetailerUser()
        capabilitiesClient.setUserCapabilities(sessionData.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        capabilitiesClient.doWhileDisablingCapabilities {
            assertThat(sessionCanPlaceOrderProducer.produce(sessionData)).isTrue()
        }
    }

    @Test
    fun `returns false if non-retailer does not have access to capabilities`() {
        val sessionData = sessionDataProvider.setBrandUser()
        capabilitiesClient.setUserCapabilities(sessionData.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        capabilitiesClient.doWhileDisablingCapabilities {
            assertThat(sessionCanPlaceOrderProducer.produce(sessionData)).isFalse()
        }
    }
}
