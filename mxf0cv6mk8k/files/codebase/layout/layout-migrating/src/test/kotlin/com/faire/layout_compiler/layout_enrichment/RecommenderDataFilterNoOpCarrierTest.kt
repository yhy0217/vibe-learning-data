package com.faire.layout_compiler.layout_enrichment

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.restricted_products.RestrictedProductRule
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MIN_TILES = 5

/**
 * Component recommenders emit an invisible [ComponentType.NO_OP_LAYOUT_ELEMENT] carrier to record an experiment
 * assignment on a request where they render nothing — see the PDP mini-shop bestsellers experiment. The carrier holds no
 * recovery keys on purpose, so the carousel tile minimum would filter it out and take the exposure with it.
 */
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataFilterNoOpCarrierTest {
    private val settings = mockk<Settings>()

    private val filter = RecommenderDataFilter(
        pageLayoutBrandExclusionRulesHelperFactory = mockk(relaxed = true),
        settings = settings,
        categoryTreeService = mockk(relaxed = true),
        clock = mockk(relaxed = true),
        urlFactoryBuilderProvider = mockk(relaxed = true),
        recommendableBrandsFilter = mockk(relaxed = true),
        retailerBrandInsightsFetcher = mockk(relaxed = true),
    )

    init {
        every { settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT) } returns MIN_TILES
    }

    @Test
    fun `keeps a no-op carrier that has no recovery keys`() {
        val carrier = productTilesData(type = ComponentType.NO_OP_LAYOUT_ELEMENT, recoveryKeys = listOf())

        assertThat(filterOrRemove(carrier)).isSameAs(carrier)
    }

    @Test
    fun `still removes a real carousel that has too few recovery keys`() {
        val thinCarousel = productTilesData(
            type = ComponentType.PRODUCT_TILE_CAROUSEL,
            recoveryKeys = List(MIN_TILES - 1) { ProductForEnrichment(token = "p_$it".toToken()) },
        )

        assertThat(filterOrRemove(thinCarousel)).isNull()
    }

    @Test
    fun `keeps a real carousel that has enough recovery keys`() {
        val carousel = productTilesData(
            type = ComponentType.PRODUCT_TILE_CAROUSEL,
            recoveryKeys = List(MIN_TILES) { ProductForEnrichment(token = "p_$it".toToken()) },
        )

        assertThat(filterOrRemove(carousel)).isSameAs(carousel)
    }

    // Content filtering is disabled so the only thing under test is the insufficient-elements check.
    private fun filterOrRemove(data: RecommenderDataWithProductTiles): RecommenderData? = filter.filterOrRemoveRecommenderData(
        recommenderData = data,
        retailerToken = null,
        tokenIdsToBrands = mapOf(),
        tokenIdToProducts = mapOf(),
        tokenIdToFlashSales = mapOf(),
        restrictedProductRule = mockk<RestrictedProductRule>(relaxed = true),
        includeSalesPausedProducts = true,
        enableContentFiltering = false,
        context = context(),
    )

    private fun context(): LayoutCompilerContext = mockk {
        every { recommenderByClassName } returns mapOf()
        every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<ProductForEnrichment>>()) } answers {
            firstArg<WithTileRecoveryKeys<ProductForEnrichment>>().recoveryKeys
        }
    }

    private fun productTilesData(
        type: ComponentType,
        recoveryKeys: List<ProductForEnrichment>,
    ): RecommenderDataWithProductTiles = FakeProductTilesData(type = type, recoveryKeys = recoveryKeys)

    private data class FakeProductTilesData(
        override val type: ComponentType,
        override val recoveryKeys: List<ProductForEnrichment>,
    ) : RecommenderDataWithProductTiles {
        override val identifier: String? = null
        override val recommenderClassName: String? = "FakeComponentRecommender"
        override val onClickEventName: String? = null
        override val showVerticalImagery: Boolean? = null
    }
}
