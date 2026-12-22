package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.retailers.RadiusCalculator
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandExclusivityRestrictionsProducerTest {
    private val radiusCalculatorStub = mockk<RadiusCalculator>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<RadiusCalculator>().toInstance(radiusCalculatorStub)
        }
    }

    @Inject
    private lateinit var producer: BrandExclusivityRestrictionsProducer

    @Test
    fun `produces returns restricted brands from radius calculator`() {
        val retailerToken = Token.generate<RETAILER>()
        val cartRetailer = CartRetailerFixture.create(token = retailerToken)
        val expectedBrands = setOf(Token.generate<BRAND>(), Token.generate<BRAND>())

        every { radiusCalculatorStub.getRestrictedBrandsForRetailer(retailerToken) } returns expectedBrands

        assertThat(producer.produces(cartRetailer = cartRetailer)).isEqualTo(expectedBrands)
    }

    @Test
    fun `produces returns empty set when there are no restricted brands`() {
        val retailerToken = Token.generate<RETAILER>()
        val cartRetailer = CartRetailerFixture.create(token = retailerToken)

        every { radiusCalculatorStub.getRestrictedBrandsForRetailer(retailerToken) } returns setOf()
        assertThat(producer.produces(cartRetailer = cartRetailer)).isEmpty()

        every { radiusCalculatorStub.getRestrictedBrandsForRetailer(retailerToken) } returns null
        assertThat(producer.produces(cartRetailer = cartRetailer)).isEmpty()
    }

    @Test
    fun `produces handles multiple calls correctly`() {
        val retailerToken1 = Token.generate<RETAILER>()
        val retailerToken2 = Token.generate<RETAILER>()
        val cartRetailer1 = CartRetailerFixture.create(token = retailerToken1)
        val cartRetailer2 = CartRetailerFixture.create(token = retailerToken2)

        val expectedBrands1 = setOf(Token.generate<BRAND>())
        val expectedBrands2 = setOf(Token.generate<BRAND>(), Token.generate<BRAND>())

        every { radiusCalculatorStub.getRestrictedBrandsForRetailer(retailerToken1) } returns expectedBrands1
        every { radiusCalculatorStub.getRestrictedBrandsForRetailer(retailerToken2) } returns expectedBrands2

        assertThat(producer.produces(cartRetailer = cartRetailer1)).isEqualTo(expectedBrands1)
        assertThat(producer.produces(cartRetailer = cartRetailer2)).isEqualTo(expectedBrands2)
    }
}
