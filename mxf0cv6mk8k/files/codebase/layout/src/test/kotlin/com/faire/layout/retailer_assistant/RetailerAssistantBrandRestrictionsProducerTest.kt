package com.faire.layout.retailer_assistant

import com.faire.address.GeoConstraints.FAIRE_EMPLOYEE_BRAND_GEOCONSTRAINT
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.restrictions.fromRetailer
import com.faire.proto.data.BrandRestriction
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_A = Token.generate<BRAND>()
private val BRAND_B = Token.generate<BRAND>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantBrandRestrictionsProducerTest {
    private val brandRestrictionRules = mockk<BrandRestrictionRules>()
    private val producer = RetailerAssistantBrandRestrictionsProducer(brandRestrictionRules)

    @Test
    fun `maps brand restrictions from loaded layout brands without recording retailer experiment`() {
        val layoutRetailer = LayoutRetailer(
            token = RETAILER_TOKEN.id,
            countryCode = "USA",
            isOnlineOnly = true,
        )
        val layoutBrandA = LayoutBrand(
            token = BRAND_A.id,
            name = "Brand A",
            forbidsOnlineOnlyRetailers = true,
        )
        val layoutBrandB = LayoutBrand(token = BRAND_B.id, name = "Brand B")
        val expectedBrandsByToken = mapOf(
            BRAND_A to BrandRestrictionsBrand.fromLayoutBrand(layoutBrandA),
            BRAND_B to BrandRestrictionsBrand.fromLayoutBrand(layoutBrandB),
        )
        every {
            brandRestrictionRules.getRetailerRestrictionsWithRetailerAndBrands(
                brandRestrictionsRetailer = BrandRestrictionsRetailer.fromRetailer(layoutRetailer),
                brandsByToken = expectedBrandsByToken,
                assignRetailerExperiment = false,
            )
        } returns mapOf(
            BRAND_A to listOf(
                BrandRestriction.RETAILER_REGION_BANNED,
                BrandRestriction.ONLINE_ONLY_RETAILER_BANNED,
                BrandRestriction.SOCIAL_SELLER_RETAILER_BANNED,
                BrandRestriction.BUSINESS_USE_BUYER_BANNED,
                BrandRestriction.BRAND_RESTRICTION_UNKNOWN,
            ),
            BRAND_B to listOf(),
        )

        val result = producer.produces(
            layoutRetailer = layoutRetailer,
            activeBrandsByToken = mapOf(
                BRAND_A to layoutBrandA,
                BRAND_B to layoutBrandB,
            ),
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                BRAND_A to listOf(
                    RetailerRestriction.REGION_BANNED,
                    RetailerRestriction.ONLINE_ONLY_RETAILERS_BANNED,
                    RetailerRestriction.SOCIAL_SELLER_RETAILERS_BANNED,
                    RetailerRestriction.BUSINESS_USE_BUYERS_BANNED,
                ),
                BRAND_B to listOf(),
            ),
        )
    }

    @Test
    fun `returns null when layout retailer is null so downstream fails closed`() {
        val employeeBrand = LayoutBrand(
            token = BRAND_A.id,
            name = "Faire Employee Brand",
            restrictedGeoConstraints = listOf(FAIRE_EMPLOYEE_BRAND_GEOCONSTRAINT),
        )
        val normalBrand = LayoutBrand(token = BRAND_B.id, name = "Normal Brand")

        val result = producer.produces(
            layoutRetailer = null,
            activeBrandsByToken = mapOf(
                BRAND_A to employeeBrand,
                BRAND_B to normalBrand,
            ),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when layout retailer has no token or country so downstream fails closed`() {
        val activeBrands = mapOf(BRAND_A to LayoutBrand(token = BRAND_A.id, name = "Brand A"))

        val withoutToken = producer.produces(
            layoutRetailer = LayoutRetailer(token = null, countryCode = "USA"),
            activeBrandsByToken = activeBrands,
        )
        val withoutCountry = producer.produces(
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, countryCode = null),
            activeBrandsByToken = activeBrands,
        )

        assertThat(withoutToken).isNull()
        assertThat(withoutCountry).isNull()
    }

    @Test
    fun `returns empty map when active brands are empty for resolved retailer`() {
        val result = producer.produces(
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, countryCode = "USA"),
            activeBrandsByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }
}
