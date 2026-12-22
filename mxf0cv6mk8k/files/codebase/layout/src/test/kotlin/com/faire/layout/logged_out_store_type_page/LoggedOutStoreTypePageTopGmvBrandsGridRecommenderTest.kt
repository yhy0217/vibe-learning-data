package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID
import com.faire.layout.logged_out.category_page.top_brands.LoggedOutTopGmvBrandsGridLayoutElementPopulator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageTopGmvBrandsGridRecommenderTest {

    private val googleStoreTypeTopC1Resolver = mockk<GoogleStoreTypeTopC1Resolver>()
    private val storeTypeTree = mockk<CategoryTree>()
    private val populator = mockk<LoggedOutTopGmvBrandsGridLayoutElementPopulator>()

    private lateinit var recommender: LoggedOutStoreTypePageTopGmvBrandsGridRecommender

    @BeforeEach
    fun setUp() {
        recommender = LoggedOutStoreTypePageTopGmvBrandsGridRecommender(
            googleStoreTypeTopC1Resolver = googleStoreTypeTopC1Resolver,
            populator = populator,
        )
    }

    @Test
    fun `recommend emits brand grid with the store type page surface container`() {
        val element = recommender.recommend(mockk<LayoutCalculatorContext>()).single()
        with(element) {
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE)
            assertThat(onClickEventName).isEqualTo(LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID)
        }
        with(element.loggingData?.componentContainerDefinition?.brandContainerDefinition) {
            assertThat(this?.brandSurfaceContainer)
                .isEqualTo(BrandSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID)
            assertThat(this?.brandContainerVariant)
                .isEqualTo(BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `recommend sets priority so the grid slots between popular products and the top-C3 carousel`() {
        // Pin the priority contract: a null priority would sort behind every prioritized
        // store-type element in ComponentRecommenderDataDynamoProvider.list, regressing the
        // intended slot reserved in LayoutPriorities (between popular products and top C3).
        val element = recommender.recommend(mockk<LayoutCalculatorContext>()).single()
        assertThat(element.priority).isEqualTo(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID)
        assertThat(element.priority)
            .isLessThan(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL)
            .isGreaterThan(LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL)
    }

    @Test
    fun `opts out of token shuffling so the populator's curated-first ordering is preserved`() {
        // Without this opt-out, LayoutElementRecommender.maybeShuffleTokensInLayoutElement would
        // Gaussian-shuffle brand tokens for any displayPage != CATEGORY_PAGE and destroy the
        // curated-first ordering the shared populator (and its unit test) guarantee.
        assertThat(recommender.config.shuffleTokens).isFalse()
    }

    @Test
    fun `updateOrRemoveElement returns null when context has no store type`() {
        val context = mockk<LayoutCompilerContext> {
            every { loggedOutGoogleStoreType } returns null
        }
        assertThat(recommender.updateOrRemoveElement(context, mockk())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when no mapped C1 is on the navigation tree`() {
        val context = storeTypeContext()
        every { googleStoreTypeTopC1Resolver.findTopC1Category("gst", storeTypeTree) } returns null
        assertThat(recommender.updateOrRemoveElement(context, mockk())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when the resolved top C1 has a blank urlId`() {
        val context = storeTypeContext()
        every { googleStoreTypeTopC1Resolver.findTopC1Category("gst", storeTypeTree) } returns
            Category(pathIdentifier = "kids_baby", urlId = " ", treeLevel = 1)

        assertThat(recommender.updateOrRemoveElement(context, mockk())).isNull()
    }

    @Test
    fun `updateOrRemoveElement delegates the resolved top C1 to the shared populator`() {
        val baseElement = mockk<LayoutElement>()
        val populatedElement = mockk<LayoutElement>()
        val context = storeTypeContext()
        every { googleStoreTypeTopC1Resolver.findTopC1Category("gst", storeTypeTree) } returns
            Category(pathIdentifier = "kids_baby", urlId = "Kids & Baby", treeLevel = 1)
        every { populator.populate(baseElement, "Kids & Baby", context, surface = "store_type_page") } returns
            populatedElement

        assertThat(recommender.updateOrRemoveElement(context, baseElement)).isSameAs(populatedElement)
    }

    private fun storeTypeContext(): LayoutCompilerContext = mockk {
        every { loggedOutGoogleStoreType } returns "gst"
        every { navigationTree } returns storeTypeTree
    }
}
