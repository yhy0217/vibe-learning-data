package com.faire.layout.brand_page

import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.brand_page.producers.BrandPageGridPageTemplatesResolver
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.FlowComponentGroup
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSection
import com.faire.layout_compiler.page_template.TemplateSectionRenderer
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.reflect.KClass

private const val PAGE_SIZE = 60
private const val LARGE_CATALOG_TOTAL = 5_000L
private const val DIVIDER_NAME = "brand_page_feed_carousel_divider"
private const val CATALOG_TOTAL = 219L
private const val FAIRE_SOURCE = "faire_source_mini_shop"
private const val BYML = "brands_you_may_like"
private const val BWSA = "brands_with_similar_attributes"
private const val PWSLY = "popular_with_stores_like_yours"
private const val SPFOB = "similar_products_from_other_brands"
private val FRAMING_SOURCES = setOf(
    BrandPageFeedRecommenderSource.resultsHeader,
    BrandPageFeedRecommenderSource.navCarousel,
)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedLayoutCompilerTest {
    private val compiler = compiler(isFourColumnTablet = false)

    @Test
    @Requirement("BPIS-22")
    fun `page template is a tile-only grid with brand page column widths`() {
        val template = compiler.getPageTemplate(
            context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = LARGE_CATALOG_TOTAL),
        )
        val groups = flowGroups(template)

        assertThat(template.config.allRecommenders).contains(
            BrandPageFeedGridRecommender::class,
            BrandPageFaireSourceMiniShopProductGridSduiRecommender::class,
            BrandPageBrandsYouMayLikeSduiRecommender::class,
            BrandPageBrandsWithSimilarAttributesSduiRecommender::class,
            BrandPagePosProductsYouMightKnowSduiRecommender::class,
            BrandPageProductsYouMightKnowSduiRecommender::class,
            BrandPagePopularWithStoresLikeYoursSduiRecommender::class,
            BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class,
            BrandPageFeedNavCarouselRecommender::class,
        )
        assertThat(template.config.allRecommenders)
            .doesNotContain(BrandPageFaireSourceMiniShopHeaderSduiRecommender::class)
        assertThat(groups.map { it.source }).containsExactly(
            BrandPageFeedRecommenderSource.grid,
            BrandPageFeedRecommenderSource.faireSource,
            BrandPageFeedRecommenderSource.grid,
            BrandPageFeedRecommenderSource.firstCarousel,
            BrandPageFeedRecommenderSource.grid,
            BrandPageFeedRecommenderSource.secondCarousel,
            BrandPageFeedRecommenderSource.grid,
            BrandPageFeedRecommenderSource.thirdCarousel,
            BrandPageFeedRecommenderSource.grid,
        )
        with(groups.last()) {
            assertThat(source).isEqualTo(BrandPageFeedRecommenderSource.grid)
            assertThat(responsive.mobileAndAbove.width).isEqualTo(ComponentWidths.ONE_HALF)
            assertThat(responsive.tabletAndAbove.width).isEqualTo(ComponentWidths.ONE_FIFTH)
            assertThat(responsive.desktopAndAbove.width).isEqualTo(ComponentWidths.ONE_FIFTH)
            assertThat(responsive.xLargeAndAbove.width).isEqualTo(ComponentWidths.ONE_SIXTH)
            assertThat(responsive.mobileAndAbove.count).isEqualTo(60)
        }
        assertThat(groups.dropLast(1).map { it.responsive.mobileAndAbove.count }).containsOnly(0)
        assertThat(template.config.allRecommenders).doesNotContain(BrandPageBuyFromSamplesSduiRecommender::class)
    }

    @Test
    fun `page template gives tablet quarter-width tiles when the templates have a four-column tablet`() {
        val template = compiler(isFourColumnTablet = true).getPageTemplate(
            context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = LARGE_CATALOG_TOTAL),
        )

        with(flowGroups(template).last()) {
            assertThat(responsive.tabletAndAbove.width).isEqualTo(ComponentWidths.ONE_QUARTER)
            assertThat(responsive.desktopAndAbove.width).isEqualTo(ComponentWidths.ONE_FIFTH)
        }
    }

    @Test
    @Requirement("BPIS-26")
    fun `page template leads the feed with the full-width nav carousel and results header before any tiles`() {
        val groups = allFlowGroups(
            compiler.getPageTemplate(context(pageNumber = 1, pageSize = 60, catalogTotal = 5_000L)),
        )

        assertThat(groups.take(2).map { it.source }).containsExactly(
            BrandPageFeedRecommenderSource.navCarousel,
            BrandPageFeedRecommenderSource.resultsHeader,
        )
        assertThat(groups.drop(2).map { it.source }).doesNotContain(
            BrandPageFeedRecommenderSource.navCarousel,
            BrandPageFeedRecommenderSource.resultsHeader,
        )
        assertThat(groups.take(2).map { it.responsive.mobileAndAbove }).allSatisfy {
            assertThat(it.width).isEqualTo(ComponentWidths.FULL_WIDTH)
            assertThat(it.count).isEqualTo(1)
        }
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 2 of a large catalog emits Faire Source at 60 and the first carousel at 90`() {
        val groups = flowGroups(pageNumber = 2, pageSize = PAGE_SIZE, catalogTotal = LARGE_CATALOG_TOTAL)

        assertThat(mobileCounts(groups)).containsExactly(0, 3, 30, 3, 0, 0, 0, 0, 30)
        assertThat(desktopCounts(groups)).containsExactly(0, 1, 30, 1, 0, 0, 0, 0, 30)
        assertThat(groups[1].source).isEqualTo(BrandPageFeedRecommenderSource.faireSource)
        assertThat(groups[3].source).isEqualTo(BrandPageFeedRecommenderSource.firstCarousel)
        assertThat(groups.filterIndexed { index, _ -> index % 2 == 1 }.map { it.responsive.mobileAndAbove.width })
            .containsOnly(ComponentWidths.FULL_WIDTH)
    }

    @Test
    @Requirement("BPIS-27")
    fun `page 2 on the mobile app leaves room for two dividers around each recommender's carousel`() {
        val groups = flowGroups(
            pageNumber = 2,
            pageSize = PAGE_SIZE,
            catalogTotal = LARGE_CATALOG_TOTAL,
            platform = Platform.APP,
        )

        assertThat(mobileCounts(groups)).containsExactly(0, 3, 30, 3, 0, 0, 0, 0, 30)
    }

    @Test
    @Requirement("BPIS-27")
    fun `page 3 on the mobile app reserves dividers for each recommender in the third carousel slot`() {
        val groups = flowGroups(
            pageNumber = 3,
            pageSize = PAGE_SIZE,
            catalogTotal = LARGE_CATALOG_TOTAL,
            platform = Platform.APP,
        )

        assertThat(mobileCounts(groups)).containsExactly(0, 0, 0, 0, 0, 3, 30, 12, 30)
    }

    @Test
    @Requirement("BPIS-4")
    fun `page 2 with a four-column tablet puts the first carousel after 92 tiles on tablet`() {
        val groups = flowGroups(
            compiler(isFourColumnTablet = true).getPageTemplate(
                context(pageNumber = 2, pageSize = PAGE_SIZE, catalogTotal = LARGE_CATALOG_TOTAL),
            ),
        )

        assertThat(groups.map { it.responsive.tabletAndAbove.count }).containsExactly(0, 1, 32, 1, 0, 0, 0, 0, 28)
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 3 leads with the second carousel at 120 and splits tiles around the third at 150`() {
        val groups = flowGroups(pageNumber = 3, pageSize = PAGE_SIZE, catalogTotal = LARGE_CATALOG_TOTAL)

        assertThat(mobileCounts(groups)).containsExactly(0, 0, 0, 0, 0, 3, 30, 12, 30)
        assertThat(groups[5].source).isEqualTo(BrandPageFeedRecommenderSource.secondCarousel)
        assertThat(groups[7].source).isEqualTo(BrandPageFeedRecommenderSource.thirdCarousel)
    }

    @Test
    @Requirement("BPIS-4")
    fun `page 2 of a 65-item catalog isolates the first carousel on mobile and stacks on desktop`() {
        val groups = flowGroups(pageNumber = 2, pageSize = 60, catalogTotal = 65L)

        assertThat(mobileCounts(groups)).containsExactly(0, 3, 5, 3, 0, 3, 0, 12, 0)
        assertThat(desktopCounts(groups)).containsExactly(5, 1, 0, 1, 0, 1, 0, 4, 0)
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 3 of a 219-product catalog moves the third carousel up to 120 when the second carousel is empty`() {
        val mobileOrder = renderedMobileOrder(
            pageNumber = 3,
            catalogTotal = CATALOG_TOTAL,
            producerOutput = mapOf(
                BrandPageFeedGridRecommender::class to productTiles(121..180),
                BrandPageFaireSourceMiniShopProductGridSduiRecommender::class to listOf(namedComponent(FAIRE_SOURCE)),
                BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
                BrandPagePopularWithStoresLikeYoursSduiRecommender::class to listOf(namedComponent(PWSLY)),
            ),
        )

        assertThat(mobileOrder).containsExactlyElementsOf(listOf(PWSLY) + productNames(121..180))
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 2 of a 219-product catalog keeps Faire Source at 60 and Brands You May Like at 90`() {
        val mobileOrder = renderedMobileOrder(
            pageNumber = 2,
            catalogTotal = CATALOG_TOTAL,
            producerOutput = mapOf(
                BrandPageFeedGridRecommender::class to productTiles(61..120),
                BrandPageFaireSourceMiniShopProductGridSduiRecommender::class to listOf(namedComponent(FAIRE_SOURCE)),
                BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
            ),
        )

        assertThat(mobileOrder).containsExactlyElementsOf(
            listOf(FAIRE_SOURCE) + productNames(61..90) + listOf(BYML) + productNames(91..120),
        )
    }

    @Test
    @Requirement("BPIS-3")
    fun `page 2 moves Brands You May Like up to 60 when the brand has no Faire Source carousel`() {
        val mobileOrder = renderedMobileOrder(
            pageNumber = 2,
            catalogTotal = CATALOG_TOTAL,
            producerOutput = mapOf(
                BrandPageFeedGridRecommender::class to productTiles(61..120),
                BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
            ),
        )

        assertThat(mobileOrder).containsExactlyElementsOf(listOf(BYML) + productNames(61..120))
    }

    @Test
    @Requirement("BPIS-2")
    fun `requested page size above 60 uses the coerced 60-tile insertion pages`() {
        val groups = flowGroups(pageNumber = 1, pageSize = 100, catalogTotal = LARGE_CATALOG_TOTAL)

        assertThat(mobileCounts(groups)).containsExactly(0, 0, 0, 0, 0, 0, 0, 0, 60)
    }

    @Test
    @Requirement("BPIS-27")
    fun `app feed references each component at most once per viewport around one carousel`() {
        val configs = renderFeed(
            catalogTotal = 7L,
            carousels = mapOf(BrandPageBrandsYouMayLikeSduiRecommender::class to "brands_you_may_like"),
        )

        assertEachViewportReferencesComponentsOnce(configs)
        assertThat(mobileComponentNames(configs)).containsExactly(
            *tileNames(7),
            DIVIDER_NAME,
            "brands_you_may_like",
            DIVIDER_NAME,
        )
    }

    @Test
    @Requirement("BPIS-27")
    fun `web feed shares hairline dividers between stacked carousels on mobile only`() {
        val configs = renderFeed(
            catalogTotal = 7L,
            carousels = mapOf(
                BrandPageBrandsYouMayLikeSduiRecommender::class to "brands_you_may_like",
                BrandPageBrandsWithSimilarAttributesSduiRecommender::class to "brands_with_similar_attributes",
            ),
            platform = Platform.WEB,
        )

        assertEachViewportReferencesComponentsOnce(configs)
        assertThat(mobileComponentNames(configs)).containsExactly(
            *tileNames(7),
            DIVIDER_NAME,
            "brands_you_may_like",
            DIVIDER_NAME,
            "brands_with_similar_attributes",
            DIVIDER_NAME,
        )
        assertThat(tabletComponentNames(configs)).containsExactly(
            *tileNames(7),
            "brands_you_may_like",
            "brands_with_similar_attributes",
        )
    }

    @Test
    @Requirement("BPIS-27")
    fun `app feed references each component at most once per viewport around stacked carousels`() {
        val configs = renderFeed(
            catalogTotal = 7L,
            carousels = mapOf(
                BrandPageBrandsYouMayLikeSduiRecommender::class to "brands_you_may_like",
                BrandPageBrandsWithSimilarAttributesSduiRecommender::class to "brands_with_similar_attributes",
            ),
        )

        assertEachViewportReferencesComponentsOnce(configs)
        assertThat(mobileComponentNames(configs)).containsExactly(
            *tileNames(7),
            DIVIDER_NAME,
            "brands_you_may_like",
            DIVIDER_NAME,
            "brands_with_similar_attributes",
            DIVIDER_NAME,
        )
    }

    @Test
    @Requirement("BPIS-31")
    fun `getPageTemplate fails when catalog total is missing`() {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.catalogTotalResults } returns null

        assertThatThrownBy { compiler.getPageTemplate(context) }
            .isIllegalStateException("Brand page feed placement requires catalog total from search")
    }

    @ParameterizedTest
    @CsvSource("219, false", "219, true", "5000, false", "5000, true")
    @Requirement("BPIS-3", "BPIS-4", "BPIS-18")
    fun `independent pages preserve every product and all carousel sources including stacked slot-3 recommenders`(
        catalogTotal: Long,
        isFourColumnTablet: Boolean,
    ) {
        val carousels = mapOf<KClass<out ComponentRecommender<*, *>>, List<Component>>(
            BrandPageFaireSourceMiniShopProductGridSduiRecommender::class to listOf(namedComponent(FAIRE_SOURCE)),
            BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
            BrandPageBrandsWithSimilarAttributesSduiRecommender::class to listOf(namedComponent(BWSA)),
            BrandPagePopularWithStoresLikeYoursSduiRecommender::class to listOf(namedComponent(PWSLY)),
            BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class to listOf(namedComponent(SPFOB)),
        )
        val pageCount = ((catalogTotal + PAGE_SIZE - 1) / PAGE_SIZE).toInt()
        val pages = (1..pageCount).map {
            renderedCatalogPage(it, catalogTotal, carousels, isFourColumnTablet)
        }

        pages.first().indices.forEach { viewport ->
            val secondInsertion = if (isFourColumnTablet && viewport == 1) 92 else 90
            val fourthInsertion = if (isFourColumnTablet && viewport == 1) 152 else 150
            val order = pages.flatMap { it[viewport] }
            assertThat(order).containsExactlyElementsOf(
                productNames(1..60) + listOf(FAIRE_SOURCE) +
                    productNames(61..secondInsertion) + listOf(BYML) +
                    productNames((secondInsertion + 1)..120) + listOf(BWSA) +
                    productNames(121..fourthInsertion) + listOf(PWSLY, SPFOB) +
                    productNames((fourthInsertion + 1)..catalogTotal.toInt()),
            )
        }
    }

    @ParameterizedTest
    @CsvSource("true, true", "false, true", "false, false")
    @Requirement("BPIS-3", "BPIS-18")
    fun `separate page 2 and page 3 compiles account for earlier source availability`(
        hasFaireSource: Boolean,
        hasByml: Boolean,
    ) {
        val carousels = buildMap<KClass<out ComponentRecommender<*, *>>, List<Component>> {
            if (hasFaireSource) {
                put(BrandPageFaireSourceMiniShopProductGridSduiRecommender::class, listOf(namedComponent(FAIRE_SOURCE)))
            }
            if (hasByml) put(BrandPageBrandsYouMayLikeSduiRecommender::class, listOf(namedComponent(BYML)))
            put(BrandPageBrandsWithSimilarAttributesSduiRecommender::class, listOf(namedComponent(BWSA)))
            put(BrandPagePopularWithStoresLikeYoursSduiRecommender::class, listOf(namedComponent(PWSLY)))
        }

        val page2 = renderedCatalogPage(2, CATALOG_TOTAL, carousels).first()
        val page3 = renderedCatalogPage(3, CATALOG_TOTAL, carousels).first()

        val firstTwo = when {
            hasFaireSource -> listOf(FAIRE_SOURCE, BYML)
            hasByml -> listOf(BYML, BWSA)
            else -> listOf(BWSA, PWSLY)
        }
        assertThat(page2).containsExactlyElementsOf(
            listOf(firstTwo[0]) + productNames(61..90) + listOf(firstTwo[1]) + productNames(91..120),
        )
        val expectedPage3 = when {
            hasFaireSource -> listOf(BWSA) + productNames(121..150) + listOf(PWSLY) + productNames(151..180)
            hasByml -> listOf(PWSLY) + productNames(121..180)
            else -> productNames(121..180)
        }
        assertThat(page3).containsExactlyElementsOf(expectedPage3)
    }

    @Test
    @Requirement("BPIS-4")
    fun `a 95-product catalog collapses the second populated carousel only on wider viewports`() {
        val orders = renderedCatalogPage(pageNumber = 2, catalogTotal = 95L, carousels = bymlAndPwslyComponents())

        assertThat(orders[0]).containsExactlyElementsOf(
            listOf(BYML) + productNames(61..90) + listOf(PWSLY) + productNames(91..95),
        )
        assertThat(orders[2]).containsExactlyElementsOf(listOf(BYML) + productNames(61..95) + listOf(PWSLY))
    }

    @Test
    @Requirement("BPIS-7")
    fun `a 30-product catalog stacks populated carousels after the grid on every viewport`() {
        val orders = renderedCatalogPage(pageNumber = 1, catalogTotal = 30L, carousels = bymlAndPwslyComponents())

        assertThat(orders).containsOnly(productNames(1..30) + listOf(BYML, PWSLY))
    }

    @Test
    @Requirement("BPIS-4", "BPIS-7")
    fun `only the last carousel fills the first slot and retains viewport-specific tail collapse`() {
        val orders = renderedViewportOrders(
            pageNumber = 2,
            catalogTotal = 65L,
            producerOutput = mapOf(
                BrandPageFeedGridRecommender::class to productTiles(61..65),
                BrandPagePopularWithStoresLikeYoursSduiRecommender::class to listOf(namedComponent(PWSLY)),
            ),
        )

        assertThat(orders[0]).containsExactlyElementsOf(listOf(PWSLY) + productNames(61..65))
        assertThat(orders[2]).containsExactlyElementsOf(productNames(61..65) + listOf(PWSLY))
    }

    @Test
    @Requirement("BPIS-28")
    fun `zero-result feed preserves visible carousel order when other sources return no components`() {
        val order = renderedMobileOrder(
            pageNumber = 1,
            catalogTotal = 0L,
            producerOutput = mapOf(
                BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
                BrandPagePopularWithStoresLikeYoursSduiRecommender::class to listOf(namedComponent(PWSLY)),
            ),
        )

        assertThat(order).containsExactly(BYML, PWSLY)
    }

    @Test
    fun `product page remains continuous when no carousel source returns components`() {
        val order = renderedMobileOrder(
            pageNumber = 2,
            catalogTotal = CATALOG_TOTAL,
            producerOutput = mapOf(BrandPageFeedGridRecommender::class to productTiles(61..120)),
        )

        assertThat(order).containsExactlyElementsOf(productNames(61..120))
    }

    @Test
    @Requirement("BPIS-27")
    fun `decorateRecommenderComponents wraps carousel slots and leaves grid and framing sources unchanged`() {
        val webContext = context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = CATALOG_TOTAL, platform = Platform.WEB)
        val carousel = Component(carouselComponent = CarouselComponent())

        val decoratedCarousel = compiler.decorateRecommenderComponents(
            context = webContext,
            recommenderClass = BrandPagePopularWithStoresLikeYoursSduiRecommender::class,
            components = listOf(carousel),
        )

        assertThat(decoratedCarousel).hasSize(3)
        assertThat(decoratedCarousel.first().dividerComponent).isNotNull()
        assertThat(decoratedCarousel.last().dividerComponent).isNotNull()
        assertThat(decoratedCarousel[1].carouselComponent!!.style!!.border).isNotNull()

        val unchangedComponent = Component(loggingData = ComponentLoggingData(componentName = "non_carousel"))
        assertThat(
            listOf(
                BrandPageFeedGridRecommender::class,
                BrandPageFeedNavCarouselRecommender::class,
                BrandPageFeedResultsHeaderRecommender::class,
            ),
        ).allSatisfy { recommenderClass ->
            assertThat(
                compiler.decorateRecommenderComponents(
                    context = webContext,
                    recommenderClass = recommenderClass,
                    components = listOf(unchangedComponent),
                ),
            ).containsExactly(unchangedComponent)
        }
    }

    @Test
    @Requirement("BPIS-27")
    fun `decorateRecommenderComponents delegates grid immersion setting to slot style`() {
        val immersionCompiler = compiler(isFourColumnTablet = false, isGridImmersionEnabled = true)
        val carousel = Component(
            carouselComponent = CarouselComponent(),
            style = Component.ComponentStyle(responsiveHorizontalSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R)),
        )

        val decorated = immersionCompiler.decorateRecommenderComponents(
            context = context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = CATALOG_TOTAL, platform = Platform.WEB),
            recommenderClass = BrandPagePopularWithStoresLikeYoursSduiRecommender::class,
            components = listOf(carousel),
        )

        assertThat(decorated[1].style!!.responsiveHorizontalSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.SPACING_NONE))
    }

    @Test
    @Requirement("BPIS-34")
    fun `decorateRecommenderComponents skips extra tile bump for immersive BYML while still bumping standard BYML`() {
        val webContext = context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = CATALOG_TOTAL, platform = Platform.WEB)
        val immersiveTilesPerSlide = ResponsiveFloat(
            mobileAndAbove = 1.3f,
            tabletAndAbove = 3.3f,
            desktopAndAbove = 5f,
            xLargeAndAbove = 5f,
        )
        val standardTilesPerSlide = ResponsiveFloat(
            mobileAndAbove = 2f,
            tabletAndAbove = 4f,
            desktopAndAbove = 5f,
            xLargeAndAbove = 6f,
        )
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = "test_byml",
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = "test-request",
        )
        val immersiveTile = SDUIImmersiveBrandTileFactory.buildTile(
            brandTile = BrandTile(),
            brandToken = "b_test",
            mainImage = Image(),
            brandImpressionId = "impression-b_test",
            insiderLabelTexts = listOf(),
            productImages = listOf(),
            productContainerDefinition = ProductContainerDefinition(),
            tilePosition = 0,
            onView = listOf(),
            onClick = listOf(),
        )
        val immersiveByml = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            carouselStyle = SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(responsiveTilesPerSlide = immersiveTilesPerSlide),
                ),
            ),
            tiles = listOf(immersiveTile),
            text = SDUICarouselComponentFactory.TextSpec(),
            includeSDUITextSiblings = false,
            loggingData = loggingData,
        )
        val standardByml = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            carouselStyle = SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(responsiveTilesPerSlide = standardTilesPerSlide),
                ),
            ),
            tiles = listOf(Tile()),
            text = SDUICarouselComponentFactory.TextSpec(),
            includeSDUITextSiblings = false,
            loggingData = loggingData,
        )

        val decoratedImmersive = compiler.decorateRecommenderComponents(
            context = webContext,
            recommenderClass = BrandPageBrandsYouMayLikeSduiRecommender::class,
            components = listOf(immersiveByml),
        )
        val decoratedStandard = compiler.decorateRecommenderComponents(
            context = webContext,
            recommenderClass = BrandPageBrandsYouMayLikeSduiRecommender::class,
            components = listOf(standardByml),
        )

        assertThat(decoratedImmersive).hasSize(3)
        with(decoratedImmersive[1].carouselComponent!!.style!!) {
            assertThat(border).isNotNull()
            assertThat(tileWidth!!.fractional!!.responsiveTilesPerSlide).isEqualTo(immersiveTilesPerSlide)
        }
        assertThat(decoratedStandard[1].carouselComponent!!.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide)
            .isEqualTo(
                ResponsiveFloat(
                    mobileAndAbove = 2f,
                    tabletAndAbove = 5f,
                    desktopAndAbove = 6f,
                    xLargeAndAbove = 7f,
                ),
            )
    }

    @Test
    @Requirement("BPIS-27")
    fun `every carousel slot recommender is a ComponentProducerRecommender`() {
        val slotRecommenders = BrandPageFeedRecommenderSource.carouselSlots.flatMap { it.recommenders }

        assertThat(slotRecommenders).isNotEmpty()
        assertThat(slotRecommenders).allSatisfy { recommenderClass ->
            assertThat(ComponentProducerRecommender::class.java.isAssignableFrom(recommenderClass.java)).isTrue()
        }
    }

    private fun compiler(
        isFourColumnTablet: Boolean,
        isGridImmersionEnabled: Boolean = false,
    ): BrandPageFeedLayoutCompiler {
        return BrandPageFeedLayoutCompiler(
            layoutEntitiesProvider = mockk<LayoutEntitiesProvider>(),
            layoutCompilerContextProvider = mockk<ActionScoped<LayoutCompilerContext>>(),
            pageTemplatesResolver = mockk<BrandPageGridPageTemplatesResolver> {
                every {
                    resolve(any(), any())
                } returns BrandPageGridPageTemplates(isFourColumnTablet = isFourColumnTablet)
            },
            stringTranslator = mockk<StringTranslator>(),
            headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>(),
            settings = mockk<Settings> {
                every {
                    get(any<RetailerSessionData>(), MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
                } returns isGridImmersionEnabled
            },
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    private fun flowGroups(
        pageNumber: Int,
        pageSize: Int,
        catalogTotal: Long,
        platform: Platform = Platform.WEB,
    ): List<FlowComponentGroup> {
        return flowGroups(
            compiler.getPageTemplate(
                context(
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                    catalogTotal = catalogTotal,
                    platform = platform,
                ),
            ),
        )
    }

    private fun flowGroups(template: PageTemplate): List<FlowComponentGroup> {
        return allFlowGroups(template).filterNot { it.source in FRAMING_SOURCES }
    }

    private fun allFlowGroups(template: PageTemplate): List<FlowComponentGroup> {
        val sections = template.sectionsBuilder(SourceComponentMap.empty())
        return (sections.single() as TemplateSection.Flow).componentGroups
    }

    private fun context(
        pageNumber: Int,
        pageSize: Int,
        catalogTotal: Long,
        platform: Platform = Platform.WEB,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.platform } returns platform
        every { context.sessionData } returns mockk<RetailerSessionData>()
        every { context.pageSize } returns pageSize
        every { context.pageNumber } returns pageNumber
        every { context.catalogTotalResults } returns catalogTotal
        return context
    }

    private fun renderFeed(
        catalogTotal: Long,
        carousels: Map<KClass<out ComponentRecommender<*, *>>, String>,
        platform: Platform = Platform.APP,
    ): LayoutComponents {
        val feedContext = context(pageNumber = 1, pageSize = PAGE_SIZE, catalogTotal = catalogTotal, platform = platform)
        val template = compiler.getPageTemplate(feedContext)
        val tiles = (1..catalogTotal).map { Component(loggingData = ComponentLoggingData(componentName = "tile_$it")) }
        val slotOutput = carousels.mapValues { (recommenderClass, name) ->
            compiler.decorateRecommenderComponents(
                context = feedContext,
                recommenderClass = recommenderClass,
                components = listOf(
                    Component(
                        carouselComponent = CarouselComponent(),
                        loggingData = ComponentLoggingData(componentName = name),
                    ),
                ),
            )
        }
        val components = SourceComponentMap.create(
            producerOutput = slotOutput + (BrandPageFeedGridRecommender::class to tiles),
            sources = BrandPageFeedRecommenderSource.sources,
        )
        val section = TemplateSectionRenderer.render(
            sections = template.sectionsBuilder(components),
            components = components,
            displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
            viewInstanceIdentifier = null,
            requestId = "request",
        ).content.single().layoutSection!!

        return BrandPageFeedCarouselSlotStyle.collapseStackedDividers(
            LayoutComponents(components = section.components, layout = section.layout),
        )!!
    }

    private fun assertEachViewportReferencesComponentsOnce(layoutComponents: LayoutComponents) {
        val configs = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        val viewports = listOf(
            configs.mobileAndAbove,
            configs.tabletAndAbove,
            configs.desktopAndAbove,
            configs.xLargeAndAbove,
        )
        for (viewportConfigs in viewports) {
            assertThat(viewportConfigs.map { it.componentIndex }).doesNotHaveDuplicates()
        }
    }

    private fun mobileComponentNames(layoutComponents: LayoutComponents): List<String?> =
        componentNames(
            layoutComponents,
            layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!.mobileAndAbove,
        )

    private fun tabletComponentNames(layoutComponents: LayoutComponents): List<String?> =
        componentNames(
            layoutComponents,
            layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!.tabletAndAbove,
        )

    private fun componentNames(
        layoutComponents: LayoutComponents,
        viewportConfigs: List<ResponsiveComponentLayoutConfig>,
    ): List<String?> = viewportConfigs.map {
        layoutComponents.components[it.componentIndex!!].loggingData?.componentName
    }

    private fun tileNames(count: Int): Array<String> = Array(count) { "tile_${it + 1}" }

    private fun bymlAndPwslyComponents(): Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
        BrandPageBrandsYouMayLikeSduiRecommender::class to listOf(namedComponent(BYML)),
        BrandPagePopularWithStoresLikeYoursSduiRecommender::class to listOf(namedComponent(PWSLY)),
    )

    private fun renderedCatalogPage(
        pageNumber: Int,
        catalogTotal: Long,
        carousels: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
        isFourColumnTablet: Boolean = false,
    ): List<List<String?>> {
        return renderedViewportOrders(
            pageNumber = pageNumber,
            catalogTotal = catalogTotal,
            producerOutput = carousels + (
                BrandPageFeedGridRecommender::class to
                    productTiles(((pageNumber - 1) * PAGE_SIZE + 1)..minOf(pageNumber * PAGE_SIZE, catalogTotal.toInt()))
                ),
            isFourColumnTablet = isFourColumnTablet,
        )
    }

    private fun renderedMobileOrder(
        pageNumber: Int,
        catalogTotal: Long,
        producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
    ): List<String?> = renderedViewportOrders(pageNumber, catalogTotal, producerOutput).first()

    private fun renderedViewportOrders(
        pageNumber: Int,
        catalogTotal: Long,
        producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
        isFourColumnTablet: Boolean = false,
    ): List<List<String?>> {
        val template = compiler(isFourColumnTablet).getPageTemplate(
            context(pageNumber = pageNumber, pageSize = PAGE_SIZE, catalogTotal = catalogTotal),
        )
        val sourceComponents = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = template.config.sources,
        )
        val section = TemplateSectionRenderer.render(
            sections = template.sectionsBuilder(sourceComponents),
            components = sourceComponents,
            displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
            viewInstanceIdentifier = null,
            requestId = "brand-page-feed",
        ).content.single().layoutSection!!
        val configs = section.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        return listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove).map {
            it.map { config -> section.components[config.componentIndex!!].loggingData?.componentName }
        }
    }

    private fun productTiles(positions: IntRange): List<Component> = productNames(positions).map(::namedComponent)

    private fun productNames(positions: IntRange): List<String> = positions.map { "product_$it" }

    private fun namedComponent(name: String): Component = Component(loggingData = ComponentLoggingData(componentName = name))

    private fun mobileCounts(groups: List<FlowComponentGroup>): List<Int> =
        groups.map { it.responsive.mobileAndAbove.count }

    private fun desktopCounts(groups: List<FlowComponentGroup>): List<Int> =
        groups.map { it.responsive.desktopAndAbove.count }
}
