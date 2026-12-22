package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantReturnedBrandsProducerTest {
    private val producer = RetailerAssistantReturnedBrandsProducer()

    @Test
    fun `returns brands of visible products and explicitly requested active brands`() {
        val productBrandToken = Token.generate<BRAND>()
        val requestedBrandToken = Token.generate<BRAND>()
        val hiddenProductBrandToken = Token.generate<BRAND>()
        val productBrand = LayoutBrand(token = productBrandToken.id, active = true)
        val requestedBrand = LayoutBrand(token = requestedBrandToken.id, active = true)
        val hiddenProductBrand = LayoutBrand(token = hiddenProductBrandToken.id, active = true)
        val visibleProductToken = Token.generate<PRODUCT>()

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                brandTokens = listOf(requestedBrandToken.id),
            ),
            activeBrandsByToken = linkedMapOf(
                productBrandToken to productBrand,
                hiddenProductBrandToken to hiddenProductBrand,
                requestedBrandToken to requestedBrand,
            ),
            brandRestrictionsByBrandToken = mapOf(
                productBrandToken to listOf(),
                hiddenProductBrandToken to listOf(),
                requestedBrandToken to listOf(),
            ),
            visiblePageProductsByToken = mapOf(
                visibleProductToken to pageProduct(visibleProductToken, productBrandToken),
            ),
        )

        assertThat(returnedBrands).containsExactly(productBrand, requestedBrand)
    }

    @Test
    fun `omits inactive or unknown requested brands and hidden product brands`() {
        val hiddenProductBrandToken = Token.generate<BRAND>()
        val inactiveOrUnknownBrandToken = Token.generate<BRAND>()

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                brandTokens = listOf(inactiveOrUnknownBrandToken.id),
            ),
            activeBrandsByToken = mapOf(
                hiddenProductBrandToken to LayoutBrand(token = hiddenProductBrandToken.id, active = true),
            ),
            brandRestrictionsByBrandToken = mapOf(hiddenProductBrandToken to listOf()),
            visiblePageProductsByToken = mapOf(),
        )

        assertThat(returnedBrands).isEmpty()
    }

    @Test
    fun `drops explicitly requested brand when it has a non-dismissible brand restriction`() {
        val restrictedBrandToken = Token.generate<BRAND>()
        val visibleBrandToken = Token.generate<BRAND>()
        val restrictedBrand = LayoutBrand(token = restrictedBrandToken.id, active = true)
        val visibleBrand = LayoutBrand(token = visibleBrandToken.id, active = true)

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                brandTokens = listOf(restrictedBrandToken.id, visibleBrandToken.id),
            ),
            activeBrandsByToken = linkedMapOf(
                restrictedBrandToken to restrictedBrand,
                visibleBrandToken to visibleBrand,
            ),
            brandRestrictionsByBrandToken = mapOf(
                restrictedBrandToken to listOf(RetailerRestriction.REGION_BANNED),
                visibleBrandToken to listOf(),
            ),
            visiblePageProductsByToken = mapOf(),
        )

        assertThat(returnedBrands).containsExactly(visibleBrand)
    }

    @Test
    fun `keeps explicitly requested unrestricted brand even when all of its requested products were dropped`() {
        val requestedBrandToken = Token.generate<BRAND>()
        val unrequestedProductBrandToken = Token.generate<BRAND>()
        val requestedBrand = LayoutBrand(token = requestedBrandToken.id, active = true)
        val unrequestedProductBrand = LayoutBrand(token = unrequestedProductBrandToken.id, active = true)

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                brandTokens = listOf(requestedBrandToken.id),
            ),
            activeBrandsByToken = linkedMapOf(
                requestedBrandToken to requestedBrand,
                unrequestedProductBrandToken to unrequestedProductBrand,
            ),
            brandRestrictionsByBrandToken = mapOf(
                requestedBrandToken to listOf(),
                unrequestedProductBrandToken to listOf(),
            ),
            visiblePageProductsByToken = mapOf(),
        )

        assertThat(returnedBrands).containsExactly(requestedBrand)
    }

    @Test
    fun `fails closed and drops brands when brand restrictions are unresolved or missing an entry`() {
        val brandToken = Token.generate<BRAND>()
        val brand = LayoutBrand(token = brandToken.id, active = true)
        val request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(brandToken.id))
        val activeBrands = mapOf(brandToken to brand)

        val unresolvedResult = producer.produces(
            request = request,
            activeBrandsByToken = activeBrands,
            brandRestrictionsByBrandToken = null,
            visiblePageProductsByToken = mapOf(),
        )
        val missingEntryResult = producer.produces(
            request = request,
            activeBrandsByToken = activeBrands,
            brandRestrictionsByBrandToken = mapOf(),
            visiblePageProductsByToken = mapOf(),
        )

        assertThat(unresolvedResult).isEmpty()
        assertThat(missingEntryResult).isEmpty()
    }

    @Test
    fun `returns empty list when includeBrands is false`() {
        val productBrandToken = Token.generate<BRAND>()
        val productBrand = LayoutBrand(token = productBrandToken.id, active = true)
        val visibleProductToken = Token.generate<PRODUCT>()

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                productTokens = listOf(visibleProductToken.id),
                includeBrands = false,
            ),
            activeBrandsByToken = mapOf(productBrandToken to productBrand),
            brandRestrictionsByBrandToken = mapOf(productBrandToken to listOf()),
            visiblePageProductsByToken = mapOf(
                visibleProductToken to pageProduct(visibleProductToken, productBrandToken),
            ),
        )

        assertThat(returnedBrands).isEmpty()
    }

    @Test
    fun `returns brands when includeBrands is explicitly true`() {
        val productBrandToken = Token.generate<BRAND>()
        val productBrand = LayoutBrand(token = productBrandToken.id, active = true)
        val visibleProductToken = Token.generate<PRODUCT>()

        val returnedBrands = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                productTokens = listOf(visibleProductToken.id),
                includeBrands = true,
            ),
            activeBrandsByToken = mapOf(productBrandToken to productBrand),
            brandRestrictionsByBrandToken = mapOf(productBrandToken to listOf()),
            visiblePageProductsByToken = mapOf(
                visibleProductToken to pageProduct(visibleProductToken, productBrandToken),
            ),
        )

        assertThat(returnedBrands).containsExactly(productBrand)
    }

    private fun pageProduct(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): RetailerAssistantPageProduct {
        return RetailerAssistantPageProduct(
            product = LayoutProduct(token = productToken.id, brandToken = brandToken.id),
            options = listOf(),
        )
    }
}
