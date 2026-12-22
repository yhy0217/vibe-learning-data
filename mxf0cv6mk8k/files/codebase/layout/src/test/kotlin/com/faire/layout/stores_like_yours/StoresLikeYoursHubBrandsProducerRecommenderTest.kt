package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.BrandForEnrichment
import com.faire.layout.OnClickEventNames
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Component
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubBrandsProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val context = StoresLikeYoursHubTestContext(sessionData)
    private val brands = List(2) { Token.generate<BRAND>() }

    private val moduleData = mockk<StoresLikeYoursModuleData> {
        every { isInTreatment(sessionData) } returns true
    }
    private val brandsFetcher = mockk<DynamoBrandYouMightLikeFetcher> {
        every { brands(retailerToken) } returns StoresLikeYoursModuleResult.Available(brands)
    }
    private val brandCarouselBuilder = mockk<RecommenderBrandCarouselBuilder>()
    private val recommender = StoresLikeYoursHubBrandsProducerRecommender(
        storesLikeYoursModuleData = moduleData,
        brandsFetcher = brandsFetcher,
        brandCarouselBuilder = brandCarouselBuilder,
        stringTranslator = NoopStringTranslator(),
    )

    @Test
    fun `produces nothing when the retailer is not in treatment`() {
        every { moduleData.isInTreatment(sessionData) } returns false

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when there are no brands`() {
        every { brandsFetcher.brands(retailerToken) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces the brands as recovery keys`() {
        assertThat(recommender.produces(context)).isEqualTo(
            StoresLikeYoursHubBrandsData(
                recommenderClassName = StoresLikeYoursHubBrandsProducerRecommender::class.simpleName,
                recoveryKeys = brands.map { BrandForEnrichment(token = it) },
            ),
        )
    }

    @Test
    fun `convert builds the brand carousel with the brands copy`() {
        val data = StoresLikeYoursHubBrandsData(recoveryKeys = brands.map { BrandForEnrichment(token = it) })
        val built = listOf(Component())
        every {
            brandCarouselBuilder.buildBrandCarousel(
                context = any(),
                data = data,
                batch = any(),
                title = match { it.startsWith("layout.api.stores_like_yours_hub_brands.title") },
                componentName = OnClickEventNames.STORES_LIKE_YOURS_HUB_BRANDS,
                componentContainerData = null,
            )
        } returns built

        assertThat(recommender.convert(context, data, TileBatch.EMPTY)).isSameAs(built)
    }
}
