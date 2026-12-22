package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.BrandCartFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.TaxonomyRestrictionValueV3Fixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.restricted_products.RetailerRestrictionFetcher
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class RetailerRestrictionsProducerTest {
    private val retailerRestrictionFetcher = mockk<RetailerRestrictionFetcher>()
    private val producer = RetailerRestrictionsProducer(retailerRestrictionFetcher)

    @Test
    fun `producer returns empty map when no brand carts exist`() {
        val cartRetailer = CartRetailerFixture.create()

        every {
            retailerRestrictionFetcher.getRetailerRestrictionsByBrand(
                brandTokensToCartItems = mapOf(),
                brandTokensToCountries = mapOf(),
                toCountry = cartRetailer.toRetailerTaxInformation().taxableCountry,
                productTokensToTaxonomyTokens = mapOf(),
            )
        } returns mapOf()

        val result = producer.produces(
            cartRetailer = cartRetailer,
            cartBrands = mapOf(),
            brandCarts = listOf(),
            cartProducts = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `producer returns brand restrictions when brand carts exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val taxonomyToken1 = Token.generate<TAXONOMY_TYPE>()
        val taxonomyToken2 = Token.generate<TAXONOMY_TYPE>()

        val cartRetailer = CartRetailerFixture.create(country = Country.CAN)

        val cartBrand1 = CartBrandFixture.create(token = brandToken1, name = "Brand One")
        val cartBrand2 = CartBrandFixture.create(token = brandToken2, name = "Brand Two")

        val brandCart1 = BrandCartFixture.create(brandToken = brandToken1)
        val brandCart2 = BrandCartFixture.create(brandToken = brandToken2)

        val cartProduct1 = CartProductForCartRetrievalFixture.create(
            token = productToken1,
            brandToken = brandToken1,
            taxonomyTypeToken = taxonomyToken1,
        )
        val cartProduct2 = CartProductForCartRetrievalFixture.create(
            token = productToken2,
            brandToken = brandToken2,
            taxonomyTypeToken = taxonomyToken2,
        )

        val restriction1 = TaxonomyRestrictionValueV3Fixture.create()
        val restriction2 = TaxonomyRestrictionValueV3Fixture.create()

        val expectedRestrictions = mapOf(
            brandToken1 to listOf(restriction1),
            brandToken2 to listOf(restriction2),
        )

        every {
            retailerRestrictionFetcher.getRetailerRestrictionsByBrand(
                brandTokensToCartItems = mapOf(
                    brandToken1 to brandCart1.items,
                    brandToken2 to brandCart2.items,
                ),
                brandTokensToCountries = mapOf(
                    brandToken1 to cartBrand1.toBrandTaxInformation().taxableCountry,
                    brandToken2 to cartBrand2.toBrandTaxInformation().taxableCountry,
                ),
                toCountry = cartRetailer.toRetailerTaxInformation().taxableCountry,
                productTokensToTaxonomyTokens = mapOf(
                    productToken1 to taxonomyToken1,
                    productToken2 to taxonomyToken2,
                ),
            )
        } returns expectedRestrictions

        val result = producer.produces(
            cartRetailer = cartRetailer,
            cartBrands = mapOf(brandToken1 to cartBrand1, brandToken2 to cartBrand2),
            brandCarts = listOf(brandCart1, brandCart2),
            cartProducts = mapOf(productToken1 to cartProduct1, productToken2 to cartProduct2),
        )

        assertThat(result).containsExactly(
            brandToken1 to listOf(restriction1),
            brandToken2 to listOf(restriction2),
        )
    }
}
