package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries.FaireBrandProductOptionSkuMatchInfo
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionSkuMatchInfo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MATCHING_SKU = "Matching Sku"
private const val MATCHING_SKU_2 = "Matching Sku 2"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class SkuMatchResolverTest {
    private var nextPosOptionId = 1L
    private var nextFaireOptionId = 1L

    @Test
    fun `pairs a faire option and a pos option that share a unique sku`() {
        val faireOption = faireOption(sku = MATCHING_SKU)
        val posOption = posOption(sku = MATCHING_SKU)

        val matchedPairs = resolve(posOptions = listOf(posOption), faireOptions = listOf(faireOption))

        with(matchedPairs.single()) {
            assertThat(sku).isEqualTo(MATCHING_SKU)
            assertThat(faireOptionToken).isEqualTo(faireOption.token)
            assertThat(posOptionId).isEqualTo(posOption.id)
        }
    }

    @Test
    fun `pairs every faire option with the pos option that shares its unique sku`() {
        val faireOption1 = faireOption(sku = MATCHING_SKU)
        val faireOption2 = faireOption(sku = MATCHING_SKU_2)
        val posOption1 = posOption(sku = MATCHING_SKU)
        val posOption2 = posOption(sku = MATCHING_SKU_2)

        val matchedPairs = resolve(
            posOptions = listOf(posOption1, posOption2),
            faireOptions = listOf(faireOption1, faireOption2),
        )

        assertThat(matchedPairs).hasSize(2)
        with(matchedPairs.single { it.sku == MATCHING_SKU }) {
            assertThat(faireOptionToken).isEqualTo(faireOption1.token)
            assertThat(posOptionId).isEqualTo(posOption1.id)
        }
        with(matchedPairs.single { it.sku == MATCHING_SKU_2 }) {
            assertThat(faireOptionToken).isEqualTo(faireOption2.token)
            assertThat(posOptionId).isEqualTo(posOption2.id)
        }
    }

    @Test
    fun `does not pair a sku that is not present on both sides`() {
        val faireOption = faireOption(sku = MATCHING_SKU)
        val posOption = posOption(sku = "a different sku")

        val matchedPairs = resolve(posOptions = listOf(posOption), faireOptions = listOf(faireOption))

        assertThat(matchedPairs).isEmpty()
    }

    @Test
    fun `excludes a sku that appears on more than one faire option`() {
        val posOption = posOption(sku = MATCHING_SKU)

        val matchedPairs = resolve(
            posOptions = listOf(posOption),
            faireOptions = listOf(faireOption(sku = MATCHING_SKU), faireOption(sku = MATCHING_SKU)),
        )

        assertThat(matchedPairs).isEmpty()
    }

    @Test
    fun `excludes a sku that appears on more than one pos option`() {
        val faireOption = faireOption(sku = MATCHING_SKU)

        val matchedPairs = resolve(
            posOptions = listOf(posOption(sku = MATCHING_SKU), posOption(sku = MATCHING_SKU)),
            faireOptions = listOf(faireOption),
        )

        assertThat(matchedPairs).isEmpty()
    }

    @Test
    fun `excludes options with a null or empty sku`() {
        val matchedPairs = resolve(
            posOptions = listOf(posOption(sku = null), posOption(sku = "")),
            faireOptions = listOf(faireOption(sku = null), faireOption(sku = "")),
        )

        assertThat(matchedPairs).isEmpty()
    }

    private fun resolve(
        posOptions: List<PosProductOptionSkuMatchInfo>,
        faireOptions: List<FaireBrandProductOptionSkuMatchInfo>,
    ) = SkuMatchResolver.resolve(posOptions, faireOptions)

    private fun posOption(sku: String?) = PosProductOptionSkuMatchInfo(
        id = (nextPosOptionId++).toId(),
        sku = sku,
    )

    private fun faireOption(sku: String?) = FaireBrandProductOptionSkuMatchInfo(
        id = (nextFaireOptionId++).toId(),
        token = Token.generate<PRODUCT_OPTION>(),
        sku = sku,
    )
}
