package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.shop_integration.PosVariation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class FaireProductOptionVariationMatcherTest {
    @Test
    fun `returns true when the faire product has no undeleted options`() {
        val internalFaireProduct = faireProduct(options = listOf())

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isTrue()
    }

    @Test
    fun `returns false when an unmatched undeleted faire option has the same variations`() {
        val internalFaireProduct = faireProduct(
            options = listOf(faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Red")))),
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isFalse()
    }

    @Test
    fun `returns true when the matching faire option has already been matched`() {
        val matchedToken: Token<PRODUCT_OPTION> = "po_1".toToken()
        val internalFaireProduct = faireProduct(
            options = listOf(
                faireOption(token = matchedToken.id, variations = listOf(Variation(name = "Color", value_ = "Red"))),
            ),
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(matchedToken),
            ),
        ).isTrue()
    }

    @Test
    fun `returns true when the matching faire option is soft deleted`() {
        val internalFaireProduct = faireProduct(
            options = listOf(
                faireOption(
                    token = "po_1",
                    variations = listOf(Variation(name = "Color", value_ = "Red")),
                    lifecycleState = SOFT_DELETED,
                ),
            ),
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isTrue()
    }

    @Test
    fun `ignores pos variation dimensions that are not tracked on any undeleted faire option`() {
        val internalFaireProduct = faireProduct(
            options = listOf(faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Red")))),
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(
                    PosVariation(name = "Color", value_ = "Red"),
                    PosVariation(name = "New Option", value_ = "New Option Value"),
                ),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isFalse()
    }

    @Test
    fun `returns true when no undeleted faire option has matching variation values`() {
        val internalFaireProduct = faireProduct(
            options = listOf(faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Blue")))),
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isTrue()
    }

    @Test
    fun `returns true when the faire product has more than one undeleted option but no variation map`() {
        val internalFaireProduct = faireProduct(
            options = listOf(
                faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Red"))),
                faireOption(token = "po_2", variations = listOf(Variation(name = "Color", value_ = "Blue"))),
            ),
            variationMap = null,
        )

        assertThat(
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = setOf(PosVariation(name = "Color", value_ = "Red")),
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = setOf(),
            ),
        ).isTrue()
    }

    private fun faireProduct(
        options: List<InternalProductOption>,
        variationMap: ProductVariationMap? = ProductVariationMap(entries = listOf(ProductVariationMap.Entry(name = "Color"))),
    ): InternalProduct {
        return InternalProduct(
            token = "p_1",
            options = options,
            variationMap = variationMap,
        )
    }

    private fun faireOption(
        token: String,
        variations: List<Variation>,
        lifecycleState: LifecycleState = PUBLISHED,
    ): InternalProductOption {
        return InternalProductOption(
            token = token,
            variations = variations,
            lifecycleState = lifecycleState,
        )
    }
}
