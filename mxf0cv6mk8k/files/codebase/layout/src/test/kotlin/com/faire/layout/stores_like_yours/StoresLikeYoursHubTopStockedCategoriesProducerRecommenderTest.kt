package com.faire.layout.stores_like_yours

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.TextStyleType
import com.faire.retailers.nux.NuxTopStockedCategory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubTopStockedCategoriesProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val navigationTree = mockk<CategoryTree>()
    private val context = StoresLikeYoursHubTestContext(sessionData, navigationTree = navigationTree)
    private val candidates = listOf("home_decor", "candles", "stationery", "jewelry", "bath", "toys").mapIndexed { index, path ->
        NuxTopStockedCategory(c2CategoryPath = "home|$path", share = 0.4 - index * 0.05)
    }
    private val categories = candidates.map { candidate ->
        StoresLikeYoursCategory(
            pathIdentifier = candidate.c2CategoryPath,
            name = candidate.c2CategoryPath.substringAfter("|"),
            shareOfSpendPercent = (candidate.share * 100).toInt(),
            firstImageUrl = "https://cdn.faire.com/${candidate.c2CategoryPath}-1.png",
            secondImageUrl = "https://cdn.faire.com/${candidate.c2CategoryPath}-2.png",
            ctaLink = "/category/${candidate.c2CategoryPath}",
        )
    }

    private val moduleData = mockk<StoresLikeYoursModuleData> {
        every { isInTreatment(sessionData) } returns true
    }
    private val fetcher = mockk<DynamoTopStockedCategoriesFetcher> {
        every { topStockedCategories(retailerToken) } returns StoresLikeYoursModuleResult.Available(candidates)
    }
    private val categoryResolver = mockk<StoresLikeYoursCategoryResolver> {
        for ((candidate, category) in candidates.zip(categories)) {
            every { resolve(navigationTree, candidate) } returns category
        }
    }
    private val recommender = StoresLikeYoursHubTopStockedCategoriesProducerRecommender(
        storesLikeYoursModuleData = moduleData,
        topStockedCategoriesFetcher = fetcher,
        categoryResolver = categoryResolver,
        categoryGridBuilder = StoresLikeYoursHubCategoryGridBuilder(stringTranslator = NoopStringTranslator()),
    )

    @Test
    fun `produces nothing when the retailer is not in treatment`() {
        every { moduleData.isInTreatment(sessionData) } returns false

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when there are no top stocked categories`() {
        every { fetcher.topStockedCategories(retailerToken) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when none of the categories can be resolved`() {
        every { categoryResolver.resolve(navigationTree, any()) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces only the top four categories`() {
        assertThat(recommender.produces(context)).isEqualTo(
            StoresLikeYoursHubCategoriesData(
                recommenderClassName = StoresLikeYoursHubTopStockedCategoriesProducerRecommender::class.simpleName,
                categories = categories.take(4),
            ),
        )
    }

    @Test
    fun `skips a category that cannot be resolved and fills the grid from the next one`() {
        every { categoryResolver.resolve(navigationTree, candidates[1]) } returns null

        assertThat(recommender.produces(context)).isEqualTo(
            StoresLikeYoursHubCategoriesData(
                recommenderClassName = StoresLikeYoursHubTopStockedCategoriesProducerRecommender::class.simpleName,
                categories = listOf(categories[0]) + categories.subList(2, 5),
            ),
        )
    }

    @Test
    fun `convert builds a four column grid of category tiles`() {
        val data = StoresLikeYoursHubCategoriesData(categories = categories.take(4))

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        assertThat(component.loggingData?.componentName)
            .isEqualTo(OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES)
        val grid = component.gridComponent
        assertThat(grid?.columnLayout?.fixed?.numColumns).isEqualTo(4)
        assertThat(grid?.gridSubtitle).isEqualTo(
            SDUITextFactory.createSDUIText(
                content = "layout.api.stores_like_yours_hub_top_stocked_categories.subtitle",
                type = TextStyleType.PARAGRAPH,
            ),
        )
        assertThat(grid?.tiles).hasSize(4)
        grid?.tiles?.forEachIndexed { position, tile ->
            val category = categories[position]
            assertThat(tile.loggingData?.instanceIdentifier).isEqualTo(category.pathIdentifier)
            assertThat(tile.loggingData?.tilePosition).isEqualTo(position)
            assertThat(tile.onClick).containsExactly(Action(navigate = NavigateAction(link = category.ctaLink)))
            assertThat(tile.visualNavTile?.title).isEqualTo(category.name)
            assertThat(tile.visualNavTile?.subtitle)
                .startsWith("layout.api.stores_like_yours_hub_top_stocked_categories.share_of_spend")
                .contains(category.shareOfSpendPercent.toString())
            assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo(category.firstImageUrl)
            assertThat(tile.visualNavTile?.secondImageUrl).isEqualTo(category.secondImageUrl)
        }
    }
}
