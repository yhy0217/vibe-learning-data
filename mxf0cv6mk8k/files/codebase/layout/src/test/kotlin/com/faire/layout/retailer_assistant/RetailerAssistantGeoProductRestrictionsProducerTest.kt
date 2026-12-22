package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionInputsProducer.ProductRestrictionInputs
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductGeoRestrictionData
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.retailers.restrictions.ProductForRetailerRestrictionService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val TAXONOMY_TOKEN = Token.generate<TAXONOMY_TYPE>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantGeoProductRestrictionsProducerTest {
    private val productGeoRestrictionRules = mockk<ProductGeoRestrictionRules>()
    private val producer = RetailerAssistantGeoProductRestrictionsProducer(productGeoRestrictionRules)

    @Test
    fun `queries product geo restrictions with retailer token and product-to-brand map`() {
        val expected = mapOf(
            PRODUCT_TOKEN to listOf(
                ProductGeoRestrictionData(
                    productToken = PRODUCT_TOKEN,
                    country = Country.USA,
                    stateOrProvince = null,
                    restrictionScope = ProductGeoRestrictionScope.COUNTRY,
                ),
            ),
        )
        every {
            productGeoRestrictionRules.getProductGeoRestrictionDataForRetailer(
                retailerToken = RETAILER_TOKEN,
                productToBrandMap = mapOf(PRODUCT_TOKEN to BRAND_TOKEN),
            )
        } returns expected

        val result = producer.produces(
            ProductRestrictionInputs(
                retailerToken = RETAILER_TOKEN,
                retailerCountry = Country.USA,
                retailerShippingCountry = null,
                productToShipsFromCountry = listOf(
                    ProductForRetailerRestrictionService(
                        token = PRODUCT_TOKEN,
                        brandToken = BRAND_TOKEN,
                        name = "Product",
                        taxonomyTypeToken = TAXONOMY_TOKEN,
                    ) to Country.USA,
                ),
            ),
        )

        assertThat(result).containsExactlyEntriesOf(expected)
    }

    @Test
    fun `returns null when inputs are null and empty map when products are empty`() {
        val nullResult = producer.produces(inputs = null)
        val emptyResult = producer.produces(
            ProductRestrictionInputs(
                retailerToken = RETAILER_TOKEN,
                retailerCountry = Country.USA,
                retailerShippingCountry = null,
                productToShipsFromCountry = listOf(),
            ),
        )

        assertThat(nullResult).isNull()
        assertThat(emptyResult).isEmpty()
    }
}
