package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.toProductForRetailerRestrictionService
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val ACTIVE_BRAND_TOKEN = Token.generate<BRAND>()
private val INACTIVE_BRAND_TOKEN = Token.generate<BRAND>()
private val ACTIVE_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val INACTIVE_BRAND_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val BRANDLESS_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val TAXONOMY_TOKEN = Token.generate<TAXONOMY_TYPE>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductRestrictionInputsProducerTest {
    private val producer = RetailerAssistantProductRestrictionInputsProducer()

    @Test
    fun `builds restriction inputs for active-brand candidates and skips inactive or missing brands`() {
        val layoutRetailer = LayoutRetailer(
            token = RETAILER_TOKEN.id,
            countryCode = "GBR",
            shippingCountryCode = "USA",
        )
        val activeBrand = LayoutBrand(token = ACTIVE_BRAND_TOKEN.id, shipsFromCountry = "FRA")
        val activeProduct = layoutProduct(ACTIVE_PRODUCT_TOKEN, ACTIVE_BRAND_TOKEN)
        val inactiveBrandProduct = layoutProduct(INACTIVE_BRAND_PRODUCT_TOKEN, INACTIVE_BRAND_TOKEN)
        val brandlessProduct = layoutProduct(BRANDLESS_PRODUCT_TOKEN, brandToken = null)

        val result = producer.produces(
            layoutRetailer = layoutRetailer,
            candidatesByToken = mapOf(
                ACTIVE_PRODUCT_TOKEN to activeProduct,
                INACTIVE_BRAND_PRODUCT_TOKEN to inactiveBrandProduct,
                BRANDLESS_PRODUCT_TOKEN to brandlessProduct,
            ),
            activeBrandsByToken = mapOf(ACTIVE_BRAND_TOKEN to activeBrand),
        )!!

        with(result) {
            assertThat(retailerToken).isEqualTo(RETAILER_TOKEN)
            assertThat(retailerCountry).isEqualTo(Country.GBR)
            assertThat(retailerShippingCountry).isEqualTo(Country.USA)
            assertThat(productToShipsFromCountry).containsExactly(
                activeProduct.toProductForRetailerRestrictionService() to Country.FRA,
            )
        }
    }

    @Test
    fun `returns null when layout retailer is null or missing country`() {
        val candidates = mapOf(ACTIVE_PRODUCT_TOKEN to layoutProduct(ACTIVE_PRODUCT_TOKEN, ACTIVE_BRAND_TOKEN))
        val activeBrands = mapOf(ACTIVE_BRAND_TOKEN to LayoutBrand(token = ACTIVE_BRAND_TOKEN.id))

        val nullRetailer = producer.produces(
            layoutRetailer = null,
            candidatesByToken = candidates,
            activeBrandsByToken = activeBrands,
        )
        val missingCountry = producer.produces(
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, countryCode = null),
            candidatesByToken = candidates,
            activeBrandsByToken = activeBrands,
        )

        assertThat(nullRetailer).isNull()
        assertThat(missingCountry).isNull()
    }

    @Test
    fun `returns empty product list when candidates are empty`() {
        val result = producer.produces(
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, countryCode = "USA"),
            candidatesByToken = mapOf(),
            activeBrandsByToken = mapOf(ACTIVE_BRAND_TOKEN to LayoutBrand(token = ACTIVE_BRAND_TOKEN.id)),
        )!!

        assertThat(result.productToShipsFromCountry).isEmpty()
    }

    private fun layoutProduct(productToken: Token<PRODUCT>, brandToken: Token<BRAND>?): LayoutProduct {
        return LayoutProduct(
            token = productToken.id,
            brandToken = brandToken?.id,
            taxonomyTypeToken = TAXONOMY_TOKEN.id,
            machineTranslatedEnglishName = "Product",
        )
    }
}
