package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.recommendations.data_providers.TrendingC3sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.taxonomy.GoogleStoreTypeCategoryMappingProvider
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CANONICAL_GOOGLE_STORE_TYPE = "Clothing Boutique"
private const val STORE_TYPE_SLUG = "clothing-boutique"
private const val TOP_C1_PATH = "home_living"
private const val CAROUSEL_TITLE_KEY = "layout.logged_out_store_type_page.top_c3_carousel.title"
private const val LOWERCASE_GOOGLE_STORE_TYPE = "clothing boutique"
private const val CAROUSEL_TITLE = "Popular categories for your $LOWERCASE_GOOGLE_STORE_TYPE"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageTopC3ImageFanCarouselRecommenderTest {
    private val googleStoreTypeCategoryMappingProvider = mockk<GoogleStoreTypeCategoryMappingProvider>()
    private val googleStoreTypeTopC1Resolver = mockk<GoogleStoreTypeTopC1Resolver>()
    private val trendingC3sByC1DynamoBackendDataProvider = mockk<TrendingC3sByC1DynamoBackendDataProvider>()
    private val stringTranslator = mockk<StringTranslator>()
    private val slugResolver = mockk<GoogleStoreTypeSlugResolver>()
    private val navigationTree = mockk<CategoryTree>()

    private val recommender = LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender(
        googleStoreTypeSlugResolver = slugResolver,
        googleStoreTypeCategoryMappingProvider = googleStoreTypeCategoryMappingProvider,
        googleStoreTypeTopC1Resolver = googleStoreTypeTopC1Resolver,
        stringTranslator = stringTranslator,
        trendingC3sByC1DynamoBackendDataProvider = trendingC3sByC1DynamoBackendDataProvider,
    )

    @Test
    fun `recommender emits a single TWO_ROW_IMAGE_FAN_TILE_CAROUSEL placeholder`() {
        val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements).hasSize(1)
        with(elements.single()) {
            assertThat(type).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(LayoutElement.Placement.TOP)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(priority).isEqualTo(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL)
            assertThat(onClickEventName)
                .isEqualTo(OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL)
            assertThat(loggingData).isNull()
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when request is not a store type page request`() {
        val context = newContext(request = GetSearchPageProductTilesRequest())

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when slug does not resolve to a real Google store type`() {
        val context = newContext(
            request = storeTypeRequest("bogus-slug"),
            loggedOutGoogleStoreType = null,
        )

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null without resolving the tree when the store type has no mapped C1`() {
        stubMappedC1s()
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG))

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when no mapped C1 is on the navigation tree`() {
        stubMappedC1s("Accessories")
        every { googleStoreTypeTopC1Resolver.findTopC1Category(CANONICAL_GOOGLE_STORE_TYPE, navigationTree) } returns null
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG))

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when trending C3 list is empty`() {
        stubTopC1Category(categoryPathIdentifier = TOP_C1_PATH)
        stubTrendingC3s(categoryPathIdentifier = TOP_C1_PATH, c3PathIdentifiers = listOf())
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG))

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement caps trending C3 tiles at max tile count`() {
        val c3PathIds = List(LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender.MAX_C3_TILES + 3) { index ->
            "home_living|bedding|c3_$index"
        }
        stubTopC1Category(categoryPathIdentifier = TOP_C1_PATH)
        stubTrendingC3s(categoryPathIdentifier = TOP_C1_PATH, c3PathIdentifiers = c3PathIds)
        stubC3CategoriesInNavigationTree(c3PathIds)
        stubCarouselTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG)),
            placeholder(),
        )!!

        assertThat(result.tokens).hasSize(LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender.MAX_C3_TILES)
        assertThat(result.tokens).containsExactlyElementsOf(
            c3PathIds
                .take(LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender.MAX_C3_TILES)
                .map { "category:$it" },
        )
    }

    @Test
    fun `updateOrRemoveElement populates category-prefixed tokens for trending C3s under mapped C1`() {
        val c3PathId = "home_living|bedding|pillows"
        stubTopC1Category(categoryPathIdentifier = TOP_C1_PATH)
        stubTrendingC3s(categoryPathIdentifier = TOP_C1_PATH, c3PathIdentifiers = listOf(c3PathId))
        stubC3CategoriesInNavigationTree(listOf(c3PathId))
        stubCarouselTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG)),
            placeholder(),
        )!!

        assertThat(result.categoryPageIdentifier).isEqualTo(TOP_C1_PATH)
        assertThat(result.secondaryIdentifier).isEqualTo(STORE_TYPE_SLUG)
        assertThat(result.tokens).containsExactly("category:$c3PathId")
        assertThat(result.mainText).isEqualTo(CAROUSEL_TITLE)
    }

    private fun newContext(
        request: Message<*, *>,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        loggedOutGoogleStoreType: String? = CANONICAL_GOOGLE_STORE_TYPE,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.request } returns request
        every { context.navigationTree } returns navigationTree
        every { context.localeKey } returns localeKey
        every { context.loggedOutGoogleStoreType } returns loggedOutGoogleStoreType
        return context
    }

    private fun placeholder(): LayoutElement {
        return LayoutElement(
            type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
            placement = LayoutElement.Placement.TOP,
            platform = LayoutElement.Platform.WEB,
        )
    }

    private fun storeTypeRequest(slug: String): LoggedOutStoreTypePageLayoutRequest {
        return LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = slug)
    }

    private fun stubMappedC1s(vararg urlIds: String) {
        every {
            googleStoreTypeCategoryMappingProvider.getAllCategoriesForStoreTypeAndLevel(CANONICAL_GOOGLE_STORE_TYPE, "C1")
        } returns urlIds.toList()
    }

    private fun stubTopC1Category(categoryPathIdentifier: String) {
        stubMappedC1s("Home Decor")
        every { googleStoreTypeTopC1Resolver.findTopC1Category(CANONICAL_GOOGLE_STORE_TYPE, navigationTree) } returns
            Category(pathIdentifier = categoryPathIdentifier)
    }

    private fun stubTrendingC3s(categoryPathIdentifier: String, c3PathIdentifiers: List<String>) {
        every {
            trendingC3sByC1DynamoBackendDataProvider.getForLoggedOutRetailer(listOf(categoryPathIdentifier))
        } returns mapOf(
            TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey(
                retailerToken = DEFAULT_RETAILER_TOKEN,
                categoryPage = categoryPathIdentifier,
            ) to c3PathIdentifiers,
        )
    }

    private fun stubC3CategoriesInNavigationTree(c3PathIdentifiers: List<String>) {
        for (pathId in c3PathIdentifiers) {
            every { navigationTree.findCategoryByPathIdentifier(pathId) } returns
                Category(pathIdentifier = pathId, name = pathId, urlId = pathId)
        }
    }

    private fun stubCarouselTitle(localeKey: LocaleKey = LocaleKey.ENGLISH) {
        every { slugResolver.findLocalizedDisplayName(STORE_TYPE_SLUG, localeKey) } returns
            CANONICAL_GOOGLE_STORE_TYPE
        every {
            stringTranslator.get(
                CAROUSEL_TITLE_KEY,
                mapOf("storeTypeName" to LOWERCASE_GOOGLE_STORE_TYPE),
            )
        } returns CAROUSEL_TITLE
    }
}
