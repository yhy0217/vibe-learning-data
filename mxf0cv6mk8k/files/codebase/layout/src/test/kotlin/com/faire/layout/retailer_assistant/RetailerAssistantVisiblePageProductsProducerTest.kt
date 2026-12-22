package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetailerRestriction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val VISIBLE_BRAND = Token.generate<BRAND>()
private val RESTRICTED_BRAND = Token.generate<BRAND>()
private val VISIBLE_PRODUCT = Token.generate<PRODUCT>()
private val BRAND_RESTRICTED_PRODUCT = Token.generate<PRODUCT>()
private val PRODUCT_RESTRICTED_PRODUCT = Token.generate<PRODUCT>()
private val BRANDLESS_PRODUCT = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantVisiblePageProductsProducerTest {
    private val producer = RetailerAssistantVisiblePageProductsProducer()

    @Test
    fun `keeps products without brand or product restrictions and drops products with null brand token`() {
        val visiblePageProduct = pageProduct(VISIBLE_PRODUCT, VISIBLE_BRAND)
        val brandlessPageProduct = pageProduct(BRANDLESS_PRODUCT, brandToken = null)

        val visible = producer.produces(
            pageProductsByToken = mapOf(
                VISIBLE_PRODUCT to visiblePageProduct,
                BRANDLESS_PRODUCT to brandlessPageProduct,
            ),
            brandRestrictionsByBrandToken = mapOf(VISIBLE_BRAND to listOf()),
            productRestrictionsByProductToken = mapOf(VISIBLE_PRODUCT to listOf()),
        )

        assertThat(visible).containsExactlyEntriesOf(mapOf(VISIBLE_PRODUCT to visiblePageProduct))
    }

    @ParameterizedTest
    @EnumSource(
        value = RetailerRestriction::class,
        names = [
            "REGION_BANNED",
            "ONLINE_ONLY_RETAILERS_BANNED",
            "SOCIAL_SELLER_RETAILERS_BANNED",
            "BUSINESS_USE_BUYERS_BANNED",
        ],
    )
    fun `drops products of brands with a non-dismissible brand restriction`(restriction: RetailerRestriction) {
        val visiblePageProduct = pageProduct(VISIBLE_PRODUCT, VISIBLE_BRAND)
        val restrictedBrandPageProduct = pageProduct(BRAND_RESTRICTED_PRODUCT, RESTRICTED_BRAND)

        val visible = producer.produces(
            pageProductsByToken = mapOf(
                VISIBLE_PRODUCT to visiblePageProduct,
                BRAND_RESTRICTED_PRODUCT to restrictedBrandPageProduct,
            ),
            brandRestrictionsByBrandToken = mapOf(
                VISIBLE_BRAND to listOf(),
                RESTRICTED_BRAND to listOf(restriction),
            ),
            productRestrictionsByProductToken = mapOf(
                VISIBLE_PRODUCT to listOf(),
                BRAND_RESTRICTED_PRODUCT to listOf(),
            ),
        )

        assertThat(visible).containsExactlyEntriesOf(mapOf(VISIBLE_PRODUCT to visiblePageProduct))
    }

    @Test
    fun `drops products when both brand and product restrictions apply`() {
        val visiblePageProduct = pageProduct(VISIBLE_PRODUCT, VISIBLE_BRAND)
        val overlappingRestrictedProduct = pageProduct(BRAND_RESTRICTED_PRODUCT, RESTRICTED_BRAND)

        val visible = producer.produces(
            pageProductsByToken = mapOf(
                VISIBLE_PRODUCT to visiblePageProduct,
                BRAND_RESTRICTED_PRODUCT to overlappingRestrictedProduct,
            ),
            brandRestrictionsByBrandToken = mapOf(
                VISIBLE_BRAND to listOf(),
                RESTRICTED_BRAND to listOf(RetailerRestriction.REGION_BANNED),
            ),
            productRestrictionsByProductToken = mapOf(
                VISIBLE_PRODUCT to listOf(),
                BRAND_RESTRICTED_PRODUCT to listOf(
                    RetailerRestriction.PRODUCT_BANNED,
                    RetailerRestriction.PRODUCT_REGION_BANNED,
                ),
            ),
        )

        assertThat(visible).containsExactlyEntriesOf(mapOf(VISIBLE_PRODUCT to visiblePageProduct))
    }

    @ParameterizedTest
    @EnumSource(
        value = RetailerRestriction::class,
        names = ["PRODUCT_BANNED", "PRODUCT_REGION_BANNED"],
    )
    fun `drops products with a non-dismissible product restriction`(restriction: RetailerRestriction) {
        val visiblePageProduct = pageProduct(VISIBLE_PRODUCT, VISIBLE_BRAND)
        val restrictedPageProduct = pageProduct(PRODUCT_RESTRICTED_PRODUCT, VISIBLE_BRAND)

        val visible = producer.produces(
            pageProductsByToken = mapOf(
                VISIBLE_PRODUCT to visiblePageProduct,
                PRODUCT_RESTRICTED_PRODUCT to restrictedPageProduct,
            ),
            brandRestrictionsByBrandToken = mapOf(VISIBLE_BRAND to listOf()),
            productRestrictionsByProductToken = mapOf(
                VISIBLE_PRODUCT to listOf(),
                PRODUCT_RESTRICTED_PRODUCT to listOf(restriction),
            ),
        )

        assertThat(visible).containsExactlyEntriesOf(mapOf(VISIBLE_PRODUCT to visiblePageProduct))
    }

    @Test
    fun `fails closed and drops products when restrictions are unresolved or missing an entry`() {
        val pageProducts = mapOf(VISIBLE_PRODUCT to pageProduct(VISIBLE_PRODUCT, VISIBLE_BRAND))

        val nullBrandRestrictions = producer.produces(
            pageProductsByToken = pageProducts,
            brandRestrictionsByBrandToken = null,
            productRestrictionsByProductToken = mapOf(VISIBLE_PRODUCT to listOf()),
        )
        val nullProductRestrictions = producer.produces(
            pageProductsByToken = pageProducts,
            brandRestrictionsByBrandToken = mapOf(VISIBLE_BRAND to listOf()),
            productRestrictionsByProductToken = null,
        )
        val missingBrandEntry = producer.produces(
            pageProductsByToken = pageProducts,
            brandRestrictionsByBrandToken = mapOf(),
            productRestrictionsByProductToken = mapOf(VISIBLE_PRODUCT to listOf()),
        )
        val missingProductEntry = producer.produces(
            pageProductsByToken = pageProducts,
            brandRestrictionsByBrandToken = mapOf(VISIBLE_BRAND to listOf()),
            productRestrictionsByProductToken = mapOf(),
        )

        assertThat(nullBrandRestrictions).isEmpty()
        assertThat(nullProductRestrictions).isEmpty()
        assertThat(missingBrandEntry).isEmpty()
        assertThat(missingProductEntry).isEmpty()
    }

    private fun pageProduct(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>?,
    ): RetailerAssistantPageProduct {
        return RetailerAssistantPageProduct(
            product = LayoutProduct(token = productToken.id, brandToken = brandToken?.id),
            options = listOf(),
        )
    }
}
