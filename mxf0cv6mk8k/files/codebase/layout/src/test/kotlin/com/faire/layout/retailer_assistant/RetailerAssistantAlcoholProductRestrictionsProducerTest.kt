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
import com.faire.restricted_products.AlcoholProductUtils
import com.faire.retailers.restrictions.ProductForRetailerRestrictionService
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val ALCOHOL_PRODUCT = Token.generate<PRODUCT>()
private val UNRESTRICTED_PRODUCT = Token.generate<PRODUCT>()
private val TAXONOMY_TOKEN = Token.generate<TAXONOMY_TYPE>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantAlcoholProductRestrictionsProducerTest {
    private val alcoholProductUtils = mockk<AlcoholProductUtils>()
    private val producer = RetailerAssistantAlcoholProductRestrictionsProducer(alcoholProductUtils)

    @Test
    fun `returns alcohol-restricted product tokens for domestic alcohol check`() {
        every {
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.USA,
                shippingCountry = null,
                products = anyVararg(),
            )
        } returns mapOf(
            ALCOHOL_PRODUCT to true,
            UNRESTRICTED_PRODUCT to false,
        )

        val result = producer.produces(
            inputs = restrictionInputs(
                retailerCountry = Country.USA,
                retailerShippingCountry = null,
                productTokens = listOf(ALCOHOL_PRODUCT, UNRESTRICTED_PRODUCT),
            ),
            shipToAddress = null,
        )

        assertThat(result).containsExactly(ALCOHOL_PRODUCT)
    }

    @Test
    fun `uses ship-to address country when alcohol-enabled retailer ships to non-alcohol country`() {
        val shipToAddress = ShippingCostAddressData(
            token = null,
            country = Country.USA,
            state = null,
            city = null,
            postalCode = null,
            latLong = null,
            uspsType = null,
        )
        every {
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.GBR,
                shippingCountry = Country.USA,
                products = anyVararg(),
            )
        } returns mapOf(ALCOHOL_PRODUCT to true)

        val result = producer.produces(
            inputs = restrictionInputs(
                retailerCountry = Country.GBR,
                retailerShippingCountry = Country.GBR,
                productTokens = listOf(ALCOHOL_PRODUCT),
            ),
            shipToAddress = shipToAddress,
        )

        assertThat(result).containsExactly(ALCOHOL_PRODUCT)
    }

    @Test
    fun `falls back to retailer shipping country when ship-to address is null`() {
        every {
            alcoholProductUtils.areProductsRestrictedForSessionOrder(
                retailerCountry = Country.GBR,
                shippingCountry = Country.USA,
                products = anyVararg(),
            )
        } returns mapOf(ALCOHOL_PRODUCT to true)

        val result = producer.produces(
            inputs = restrictionInputs(
                retailerCountry = Country.GBR,
                retailerShippingCountry = Country.USA,
                productTokens = listOf(ALCOHOL_PRODUCT),
            ),
            shipToAddress = null,
        )

        assertThat(result).containsExactly(ALCOHOL_PRODUCT)
    }

    @Test
    fun `returns null when inputs are null and empty set when products are empty`() {
        val nullResult = producer.produces(inputs = null, shipToAddress = null)
        val emptyResult = producer.produces(
            inputs = restrictionInputs(
                retailerCountry = Country.USA,
                retailerShippingCountry = null,
                productTokens = listOf(),
            ),
            shipToAddress = null,
        )

        assertThat(nullResult).isNull()
        assertThat(emptyResult).isEmpty()
    }

    private fun restrictionInputs(
        retailerCountry: Country,
        retailerShippingCountry: Country?,
        productTokens: List<Token<PRODUCT>>,
    ): ProductRestrictionInputs {
        return ProductRestrictionInputs(
            retailerToken = RETAILER_TOKEN,
            retailerCountry = retailerCountry,
            retailerShippingCountry = retailerShippingCountry,
            productToShipsFromCountry = productTokens.map { token ->
                ProductForRetailerRestrictionService(
                    token = token,
                    brandToken = BRAND_TOKEN,
                    name = "Product",
                    taxonomyTypeToken = TAXONOMY_TOKEN,
                ) to retailerCountry
            },
        )
    }
}
