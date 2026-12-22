package com.faire.layout_compiler

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.events.ImpressionTester
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.OnClickEventNames.HOME_FEED
import com.faire.layout.ResponsiveValue
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.display
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.layout_compiler.producers.BaseLayoutCompilerSubgraph
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.scope.LegacyRenderingConfig
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import com.google.inject.assistedinject.FactoryModuleBuilder
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private const val PAGE_SIZE = 30
private const val TOTAL_RESULTS = 1500

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutCompilerFilteredComponentsTest {
    @MiskTestModule
    private val module = TestModule()

    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(FactoryModuleBuilder().build(FeedLayoutCompilerFactory::class.java))
                        }
                    },
                    TestFeedRecommendersModule,
                ),
            )
        }
    }

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var feedLayoutCompilerFactory: FeedLayoutCompilerFactory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var feedRecommenderFixture: TestFeedRecommenderFixture

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var products: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        products = (1..PAGE_SIZE).map { testSetupHelper.createProductForBrand(brand.token) }
    }

    @Test
    fun `first batch returns the title above the filter bar and the flow grid as layout components`() {
        val compiler = createFeedLayoutCompiler(tileCount = 3)

        val response = retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        assertThat(response.aboveFilterBarLayoutComponents!!.components.single().headerComponent).isNotNull()
        assertThat(response.aboveFilterBarLayoutComponents!!.layout!!.stackLayout).isNotNull()
        assertThat(response.layoutComponents!!.components).hasSize(3)
        assertThat(response.layoutComponents!!.components).allSatisfy {
            assertThat(it.tileWrapperComponent).isNotNull()
        }
        assertThat(response.layoutComponents!!.layout!!.flowLayout).isNotNull()
        assertThat(response.showFilters).isNull()
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(pageCount).isEqualTo(TOTAL_RESULTS.toLong() / PAGE_SIZE)
            assertThat(totalResults).isEqualTo(TOTAL_RESULTS.toLong())
        }
    }

    @Test
    fun `first batch records one impression request row and one tile row per tile starting at position 1`() {
        val compiler = createFeedLayoutCompiler(tileCount = 3)

        retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.path).isEqualTo("/retailer-homepage")
        assertThat(impressionRequest.requestId).isEqualTo("request-123")
        assertThat(impressionRequest.retailerToken).isEqualTo(retailerUser.token.toString())

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(3)
        assertThat(productImpressions.map { it.path }).containsOnly("/retailer-homepage/homepage_home_feed")
        assertThat(productImpressions.map { it.requestId }).containsOnly("request-123")
        assertThat(productImpressions.map { it.position }).containsExactly(1, 2, 3)
        assertThat(productImpressions.map { it.productToken })
            .containsExactlyElementsOf(products.take(3).map { it.token.toString() })
        assertThat(productImpressions.map { it.containerName }).allMatch { it == null }

        assertThat(impressionTester.getLayoutImpressions()).hasSize(4)
    }

    @Test
    fun `second batch records feed-absolute positions continuing after the first batch`() {
        val compiler = createFeedLayoutCompiler(tileCount = PAGE_SIZE)

        val response = retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 2,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        assertThat(response.aboveFilterBarLayoutComponents).isNull()
        assertThat(response.layoutComponents!!.components).hasSize(PAGE_SIZE)

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.path).isEqualTo("/retailer-homepage")
        assertThat(impressionRequest.requestId).isEqualTo("request-123")

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(PAGE_SIZE)
        assertThat(productImpressions.map { it.position }).containsExactlyElementsOf((31..60).toList())
        assertThat(productImpressions.map { it.path }).containsOnly("/retailer-homepage/homepage_home_feed")

        assertThat(impressionTester.getLayoutImpressions()).hasSize(PAGE_SIZE)
    }

    @Test
    fun `retrievalDebugInfoQueries reported by a recommender during update reaches the response`() {
        val queries = listOf(RetrievalQuery(namedQuery = "test_query"))
        val compiler = createFeedLayoutCompiler(tileCount = 3, gridRetrievalDebugInfoQueries = queries)

        val response = retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        assertThat(response.retrievalDebugInfoQueries).isEqualTo(queries)
    }

    @Test
    fun `retrievalDebugInfoQueries accumulates across multiple recommenders instead of one clobbering the other`() {
        val gridQuery = RetrievalQuery(namedQuery = "grid_query")
        val titleQuery = RetrievalQuery(namedQuery = "title_query")
        val compiler = createFeedLayoutCompiler(
            tileCount = 3,
            gridRetrievalDebugInfoQueries = listOf(gridQuery),
            titleRetrievalDebugInfoQueries = listOf(titleQuery),
        )

        val response = retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        assertThat(response.retrievalDebugInfoQueries).containsExactlyInAnyOrder(gridQuery, titleQuery)
    }

    @Test
    fun `short final batch records only the tiles present at feed-absolute positions`() {
        val compiler = createFeedLayoutCompiler(tileCount = 5)

        retailerUser.inSession {
            compiler.getSDUIFilteredComponents(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageNumber = 3,
                pageSize = PAGE_SIZE,
                totalResults = TOTAL_RESULTS,
                requestId = "request-123",
            )
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(5)
        assertThat(productImpressions.map { it.position }).containsExactlyElementsOf((61..65).toList())
    }

    private fun createFeedLayoutCompiler(
        tileCount: Int,
        gridRetrievalDebugInfoQueries: List<RetrievalQuery> = listOf(),
        titleRetrievalDebugInfoQueries: List<RetrievalQuery> = listOf(),
    ): LayoutCompiler<CartPageLayoutRequest> {
        feedRecommenderFixture.gridProducts = products.take(tileCount)
        feedRecommenderFixture.gridRetrievalDebugInfoQueries = gridRetrievalDebugInfoQueries
        feedRecommenderFixture.titleRetrievalDebugInfoQueries = titleRetrievalDebugInfoQueries
        return feedLayoutCompilerFactory.create(pageTemplateFactory = { feedPageTemplate() })
    }

    private fun feedPageTemplate(): PageTemplate {
        val config = object : RecommenderSource() {
            val title = source { recommender<TestFeedTitleRecommender>() }
            val grid = source { recommender<TestFeedGridRecommender>() }
        }
        return pageTemplate(config) { cfg, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.XS),
            ) {
                componentGroup(cfg.title)
            }
            flowSection(isRequiredForInteractivity = true) {
                componentGroup(cfg.grid) {
                    val displayConfig = display(count = PAGE_SIZE, width = ONE_QUARTER)
                    responsive(
                        mobileAndAbove = displayConfig,
                        tabletAndAbove = displayConfig,
                        desktopAndAbove = displayConfig,
                        xLargeAndAbove = displayConfig,
                    )
                }
            }
        }
    }

    internal class InjectableFeedLayoutCompiler @AssistedInject constructor(
        @Assisted private val pageTemplateFactory: (LayoutCompilerContext) -> PageTemplate,
    ) : LayoutCompiler<CartPageLayoutRequest>(
        displayPage = LayoutElement.DisplayPage.HOMEPAGE,
        displayPageType = DisplayPageType.HOMEPAGE,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    ) {
        override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate = pageTemplateFactory(context)
    }

    internal interface FeedLayoutCompilerFactory {
        fun create(pageTemplateFactory: (LayoutCompilerContext) -> PageTemplate): InjectableFeedLayoutCompiler
    }
}

private object TestFeedRecommendersModule : LayoutRecommendersModule() {
    override fun configure() {
        bindRecommendersFromSource<LayoutCompilerFilteredComponentsTest.InjectableFeedLayoutCompiler>(
            listOf(TestFeedGridRecommender::class, TestFeedTitleRecommender::class),
        )
        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(LayoutCompilerFilteredComponentsTest.InjectableFeedLayoutCompiler::class)
                .to<TestFeedViewLayoutProducerGraphImplementation>()
        }
    }
}

/**
 * Settable per-test state read by [TestFeedGridRecommender]/[TestFeedTitleRecommender]. Both
 * recommenders are real Guice singletons declared as producer-graph nodes (see
 * [TestFeedViewLayoutProducerGraph]), so they can't take per-test-method constructor args the way
 * a plain `OnlineComponentRecommender` test double used to — each test method resets every field
 * this fixture holds before compiling, so nothing leaks across test methods.
 */
@Singleton
internal class TestFeedRecommenderFixture @Inject constructor() {
    var gridProducts: List<ProductEvent> = listOf()
    var gridRetrievalDebugInfoQueries: List<RetrievalQuery> = listOf()
    var titleRetrievalDebugInfoQueries: List<RetrievalQuery> = listOf()
}

@ProducerGraph
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(TestFeedGridRecommender::class)
@Dependency(TestFeedTitleRecommender::class)
internal interface TestFeedViewLayoutProducerGraph : ViewLayoutProducerGraph

@Singleton
internal class TestFeedGridRecommender @Inject constructor(
    private val fixture: TestFeedRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "TestFeedGridRecommender")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
        context.addRetrievalDebugInfoQueries(fixture.gridRetrievalDebugInfoQueries)
        RecommenderSeed(recommenderClassName = getRecommenderClassName())
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: RecommenderSeed,
        batch: TileBatch,
    ): List<Component> {
        return fixture.gridProducts.mapIndexed { index, product ->
            Component(
                loggingData = ComponentLoggingData(
                    componentName = HOME_FEED,
                    requestId = context.requestId,
                    componentType = "TILE_WRAPPER_COMPONENT",
                ),
                tileWrapperComponent = TileWrapperComponent(
                    tile = Tile(
                        productTile = Tile.SduiProductTile(
                            product = LeanProductTile(
                                product = LeanProductTile.LeanProduct(
                                    token = product.token.toString(),
                                    impressionId = "imp-$index",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
    }
}

@Singleton
internal class TestFeedTitleRecommender @Inject constructor(
    private val fixture: TestFeedRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "TestFeedTitleRecommender")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
        if ((context.pageNumber ?: 1) > 1) return@produced null
        context.addRetrievalDebugInfoQueries(fixture.titleRetrievalDebugInfoQueries)
        RecommenderSeed(recommenderClassName = getRecommenderClassName())
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: RecommenderSeed,
        batch: TileBatch,
    ): List<Component> {
        return listOf(
            Component(
                loggingData = ComponentLoggingData(
                    componentName = HOME_FEED,
                    requestId = context.requestId,
                    componentType = "HEADER_COMPONENT",
                ),
                headerComponent = HeaderComponent(),
            ),
        )
    }
}
