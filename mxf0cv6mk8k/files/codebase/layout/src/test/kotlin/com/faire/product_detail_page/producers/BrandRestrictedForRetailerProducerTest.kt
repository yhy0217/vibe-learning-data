package com.faire.product_detail_page.producers

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandRestriction
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandRestrictedForRetailerProducerTest {
    private val brandRestrictionRules = mockk<BrandRestrictionRules>()
    private val dataLoader = mockk<BrandRestrictionRules.DataLoader>()
    private val brandRestrictionsRetailer = mockk<BrandRestrictions.BrandRestrictionsRetailer>()

    private val retailerToken = Token.generate<RETAILER>()
    private val restrictedBrandToken = Token.generate<BRAND>()
    private val allowedBrandToken = Token.generate<BRAND>()

    private val producer = BrandRestrictedForRetailerProducer(
        brandRestrictionRules = brandRestrictionRules,
        brandRestrictionRulesDataLoader = dataLoader,
    )

    @BeforeEach
    fun setUp() {
        every { dataLoader.getRetailer(retailerToken) } returns brandRestrictionsRetailer
    }

    @Test
    fun `returns every brand as false when the skip flag is set, without loading the retailer`() {
        val result = producer.produces(
            brandTokens = listOf(restrictedBrandToken, allowedBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = true,
        )

        assertThat(result).containsOnlyKeys(restrictedBrandToken, allowedBrandToken)
        assertThat(result.values).containsOnly(false)
    }

    @Test
    fun `returns every brand as false when the retailer token is null, without loading the retailer`() {
        val result = producer.produces(
            brandTokens = listOf(restrictedBrandToken, allowedBrandToken),
            retailerToken = null,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsOnlyKeys(restrictedBrandToken, allowedBrandToken)
        assertThat(result.values).containsOnly(false)
    }

    @Test
    fun `treats a brand with at least one restriction as restricted`() {
        stubRestrictions(
            restrictedBrandToken to listOf(BrandRestriction.RETAILER_REGION_BANNED),
            allowedBrandToken to listOf(),
        )

        val result = producer.produces(
            brandTokens = listOf(restrictedBrandToken, allowedBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsEntry(restrictedBrandToken, true)
        assertThat(result).containsEntry(allowedBrandToken, false)
    }

    @Test
    fun `treats a brand absent from the rules result as unrestricted`() {
        stubRestrictions(restrictedBrandToken to listOf(BrandRestriction.RETAILER_REGION_BANNED))

        val result = producer.produces(
            brandTokens = listOf(restrictedBrandToken, allowedBrandToken),
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = false,
        )

        assertThat(result).containsOnlyKeys(restrictedBrandToken, allowedBrandToken)
        assertThat(result).containsEntry(allowedBrandToken, false)
    }

    private fun stubRestrictions(vararg restrictions: Pair<Token<BRAND>, List<BrandRestriction>>) {
        every {
            brandRestrictionRules.getRetailerRestrictionsWithRetailer(
                brandRestrictionsRetailer = brandRestrictionsRetailer,
                brandTokens = any(),
            )
        } returns restrictions.toMap()
    }
}
