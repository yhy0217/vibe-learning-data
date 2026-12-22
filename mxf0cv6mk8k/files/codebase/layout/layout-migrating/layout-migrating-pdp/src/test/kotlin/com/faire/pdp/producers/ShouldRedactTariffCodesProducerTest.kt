package com.faire.pdp.producers

import com.faire.capabilities.CapabilitiesClient
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShouldRedactTariffCodesProducerTest {
    private val capabilitiesClient = mockk<CapabilitiesClient>()

    private val producer = ShouldRedactTariffCodesProducer(capabilitiesClient = capabilitiesClient)

    @Test
    fun `does not redact tariff codes for Faire workers`() {
        val sessionData = FakeRetailerSessionData(retailerToken = "r_retailer".toToken<RETAILER>())
        every { capabilitiesClient.isFaireWorker(sessionData) } returns true

        assertThat(producer.produces(sessionData)).isFalse()
    }

    @Test
    fun `does not redact tariff codes for brands`() {
        val sessionData = FakeBrandSessionData(brandToken = "b_brand".toToken<BRAND>())
        every { capabilitiesClient.isFaireWorker(sessionData) } returns false

        assertThat(producer.produces(sessionData)).isFalse()
    }

    @Test
    fun `redacts tariff codes for retailers`() {
        val sessionData = FakeRetailerSessionData(retailerToken = "r_retailer".toToken<RETAILER>())
        every { capabilitiesClient.isFaireWorker(sessionData) } returns false

        assertThat(producer.produces(sessionData)).isTrue()
    }

    @Test
    fun `redacts tariff codes for logged out users`() {
        val sessionData = FakeLoggedOutSessionData
        every { capabilitiesClient.isFaireWorker(sessionData) } returns false

        assertThat(producer.produces(sessionData)).isTrue()
    }
}
