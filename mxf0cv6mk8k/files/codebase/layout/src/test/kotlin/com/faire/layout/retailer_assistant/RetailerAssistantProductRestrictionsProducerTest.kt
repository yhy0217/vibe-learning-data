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
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductGeoRestrictionData
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.data.RetailerRestrictionData
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.retailers.restrictions.ProductForRetailerRestrictionService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val CATEGORY_BANNED_PRODUCT = Token.generate<PRODUCT>()
private val ALCOHOL_PRODUCT = Token.generate<PRODUCT>()
private val GEO_BANNED_PRODUCT = Token.generate<PRODUCT>()
private val UNRESTRICTED_PRODUCT = Token.generate<PRODUCT>()
private val TAXONOMY_TOKEN = Token.generate<TAXONOMY_TYPE>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductRestrictionsProducerTest {
    private val producer = RetailerAssistantProductRestrictionsProducer()

    @Test
    fun `combines category, alcohol, and product geo restrictions without duplicating PRODUCT_BANNED`() {
        val inputs = restrictionInputs(
            listOf(
                CATEGORY_BANNED_PRODUCT,
                ALCOHOL_PRODUCT,
                GEO_BANNED_PRODUCT,
                UNRESTRICTED_PRODUCT,
            ),
        )

        val result = producer.produces(
            inputs = inputs,
            categoryRestrictionsByProduct = mapOf(
                CATEGORY_BANNED_PRODUCT to RetailerRestrictionData(restriction = RetailerRestriction.PRODUCT_BANNED),
                ALCOHOL_PRODUCT to RetailerRestrictionData(restriction = RetailerRestriction.PRODUCT_BANNED),
                UNRESTRICTED_PRODUCT to RetailerRestrictionData(
                    restriction = RetailerRestriction.RETAILER_RESTRICTION_UNKNOWN,
                ),
            ),
            alcoholRestrictedProductTokens = setOf(ALCOHOL_PRODUCT),
            geoRestrictionsByProductToken = mapOf(
                GEO_BANNED_PRODUCT to listOf(geoRestrictionData(GEO_BANNED_PRODUCT)),
                CATEGORY_BANNED_PRODUCT to listOf(geoRestrictionData(CATEGORY_BANNED_PRODUCT)),
            ),
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CATEGORY_BANNED_PRODUCT to listOf(
                    RetailerRestriction.PRODUCT_BANNED,
                    RetailerRestriction.PRODUCT_REGION_BANNED,
                ),
                ALCOHOL_PRODUCT to listOf(RetailerRestriction.PRODUCT_BANNED),
                GEO_BANNED_PRODUCT to listOf(RetailerRestriction.PRODUCT_REGION_BANNED),
                UNRESTRICTED_PRODUCT to listOf(),
            ),
        )
    }

    @Test
    fun `returns null when inputs or any restriction lookup is unresolved`() {
        val inputs = restrictionInputs(listOf(UNRESTRICTED_PRODUCT))

        val nullInputs = producer.produces(
            inputs = null,
            categoryRestrictionsByProduct = mapOf(),
            alcoholRestrictedProductTokens = setOf(),
            geoRestrictionsByProductToken = mapOf(),
        )
        val nullCategory = producer.produces(
            inputs = inputs,
            categoryRestrictionsByProduct = null,
            alcoholRestrictedProductTokens = setOf(),
            geoRestrictionsByProductToken = mapOf(),
        )
        val nullAlcohol = producer.produces(
            inputs = inputs,
            categoryRestrictionsByProduct = mapOf(),
            alcoholRestrictedProductTokens = null,
            geoRestrictionsByProductToken = mapOf(),
        )
        val nullGeo = producer.produces(
            inputs = inputs,
            categoryRestrictionsByProduct = mapOf(),
            alcoholRestrictedProductTokens = setOf(),
            geoRestrictionsByProductToken = null,
        )

        assertThat(nullInputs).isNull()
        assertThat(nullCategory).isNull()
        assertThat(nullAlcohol).isNull()
        assertThat(nullGeo).isNull()
    }

    @Test
    fun `returns empty map when candidate products are empty`() {
        val result = producer.produces(
            inputs = restrictionInputs(listOf()),
            categoryRestrictionsByProduct = mapOf(),
            alcoholRestrictedProductTokens = setOf(),
            geoRestrictionsByProductToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    private fun restrictionInputs(productTokens: List<Token<PRODUCT>>): ProductRestrictionInputs {
        return ProductRestrictionInputs(
            retailerToken = RETAILER_TOKEN,
            retailerCountry = Country.USA,
            retailerShippingCountry = null,
            productToShipsFromCountry = productTokens.map { token ->
                ProductForRetailerRestrictionService(
                    token = token,
                    brandToken = BRAND_TOKEN,
                    name = "Product",
                    taxonomyTypeToken = TAXONOMY_TOKEN,
                ) to Country.FRA
            },
        )
    }

    private fun geoRestrictionData(productToken: Token<PRODUCT>): ProductGeoRestrictionData {
        return ProductGeoRestrictionData(
            productToken = productToken,
            country = Country.USA,
            stateOrProvince = null,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )
    }
}
