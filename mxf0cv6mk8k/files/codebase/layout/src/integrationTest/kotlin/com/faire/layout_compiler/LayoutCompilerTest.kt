package com.faire.layout_compiler

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.ResponsiveValue
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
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
import com.faire.proto.badges.Badge
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductWithBrandInfoTile
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.scope.LegacyRenderingConfig
import com.faire.test.RunJobs
import com.google.inject.Injector
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import com.google.inject.assistedinject.FactoryModuleBuilder
import com.google.inject.util.Modules
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import javax.annotation.Nullable
import kotlin.reflect.KClass

/**
 * Test type alias sentinel value. Use any layout request if this one is being removed.
 */
@Suppress("THIS_IS_ACTUALLY_A_LEGIT_USE_CASE_OF_TYPEALIAS")
private typealias TestLayoutRequest = CartPageLayoutRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutCompilerTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(FactoryModuleBuilder().build(LayoutCompilerFactory::class.java))
                        }
                    },
                    TestComponentRecommenderModule,
                    TestOnlineRecommendersModule,
                ),
            )
        }
    }

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var layoutCompilerFactory: LayoutCompilerFactory

    @Inject
    private lateinit var globalRecommender: TestGlobalRecommender

    @Inject
    private lateinit var onlineRecommenderFixture: TestOnlineRecommenderFixture

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var injector: Injector

    private lateinit var testRetailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)

        testRetailer = retailerUserTesterFactory.create()
    }

    @Test
    fun `layout compiler will generate sync if empty`() {
        val recommender = TestLayoutRecommenderImpl("test1", listOf("test")).injected()
        val layoutCompiler = createTestLayoutCompiler(listOf(recommender))

        val elements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        assertThat(elements).hasSize(1)
        assertThat(elements[0].onClickEventName).isEqualTo("test1")
    }

    @Test
    fun `layout compiler will generate sync if there is only global elements`() {
        val recommender = TestLayoutRecommenderImpl("test1", listOf("test")).injected()
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(recommender),
            globalRecommender = listOf(globalRecommender),
        )

        val elements = testRetailer.inSession {
            layoutCompiler.generateElements(GLOBAL)
            layoutCompiler.getLayoutElements("test")
        }
        assertThat(elements).hasSize(2)
        assertThat(elements.map { it.onClickEventName }).containsExactlyInAnyOrder("test1", "test_global")
    }

    @Test
    fun `layout compiler will remove element by min tile`() {
        val recommender1 = TestLayoutRecommenderImpl("test1", listOf(brand.token.id), minTileOverride = 2).injected()
        val layoutCompiler1 = createTestLayoutCompiler(listOf(recommender1))

        val elements1 = testRetailer.inSession {
            layoutCompiler1.getLayoutElements("test")
        }
        assertThat(elements1).isEmpty()

        val recommender2 = TestLayoutRecommenderImpl("test1", listOf(brand.token.id), minTileOverride = 1).injected()
        val layoutCompiler2 = createTestLayoutCompiler(listOf(recommender2))

        val elements = testRetailer.inSession {
            layoutCompiler2.getLayoutElements("test")
        }
        assertThat(elements).hasSize(1)
        assertThat(elements[0].layoutElementData).hasSize(1)
    }

    @Test
    fun `layout compiler enable populate token based tiles works as expected`() {
        val recommender = TestLayoutRecommenderImpl(
            "test1",
            listOf(brand.token.id),
            minTileOverride = 1,
            populateTokenBasedLayoutData = false,
        ).injected()
        val layoutCompiler = createTestLayoutCompiler(listOf(recommender))

        val elements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        assertThat(elements).hasSize(1)
        assertThat(elements[0].layoutElementData).isEmpty()
    }

    @Test
    fun `layout compiler enable content filtering works as expected`() {
        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val recommender1 = TestLayoutRecommenderImpl(
            "test1",
            listOf(brand.token.id, inactiveBrand.token.id),
            minTileOverride = 1,
            filterContent = false,
        ).injected()
        val layoutCompiler1 = createTestLayoutCompiler(listOf(recommender1))

        val elements1 = testRetailer.inSession {
            layoutCompiler1.getLayoutElements("test")
        }
        assertThat(elements1).hasSize(1)
        assertThat(elements1[0].layoutElementData).hasSize(2)
        assertThat(elements1[0].layoutElementData.map { it.brandTile!!.token })
            .isEqualTo(listOf(brand.token.id, inactiveBrand.token.id))

        val recommender2 = TestLayoutRecommenderImpl(
            "test1",
            listOf(brand.token.id, inactiveBrand.token.id),
            minTileOverride = 1,
            filterContent = true,
        ).injected()
        val layoutCompiler2 = createTestLayoutCompiler(listOf(recommender2))

        val elements2 = testRetailer.inSession {
            layoutCompiler2.getLayoutElements("test")
        }
        assertThat(elements2).hasSize(1)
        assertThat(elements2[0].layoutElementData).hasSize(1)
        assertThat(elements2[0].layoutElementData.map { it.brandTile!!.token!! })
            .isEqualTo(listOf(brand.token.id))
    }

    @Test
    fun `fetching by PageTemplate filters recommenders and renders sections`() {
        onlineRecommenderFixture.productToken = product.token.id
        onlineRecommenderFixture.brandToken = brand.token.id

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineProductRecommender::class, TestOnlineBrandRecommender::class),
            pageTemplateFactory = { ctx ->
                val config = object : RecommenderSource() {
                    val recommendations = source {
                        recommender<TestOnlineProductRecommender>()
                        recommender<TestOnlineBrandRecommender>()
                    }
                }
                pageTemplate(config) { cfg, _ ->
                    flowSection(isRequiredForInteractivity = true) {
                        componentGroup(cfg.recommendations) {
                            val displayConfig = display(count = 2, width = ONE_QUARTER)
                            responsive(
                                mobileAndAbove = displayConfig,
                                tabletAndAbove = displayConfig,
                                desktopAndAbove = displayConfig,
                                xLargeAndAbove = displayConfig,
                            )
                        }
                    }
                }
            },
        )

        val viewLayout = testRetailer.inSession {
            layoutCompiler.getSDUIPage(
                identifier = "test",
                request = CartPageLayoutRequest(),
            )
        }

        val components = viewLayout.content.flatMap { section ->
            section.layoutSection?.components ?: section.columnSection?.components ?: listOf()
        }
        assertThat(components).hasSize(2)
        assertThat(components.map { it.loggingData?.componentName })
            .containsExactlyInAnyOrder("ProductRecommender1", "BrandRecommender1")
    }

    @Test
    fun `an explicit pageTemplate passed to getSDUIPage overrides the compiler's own PageTemplate`() {
        onlineRecommenderFixture.productToken = product.token.id
        onlineRecommenderFixture.brandToken = brand.token.id

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineProductRecommender::class, TestOnlineBrandRecommender::class),
            pageTemplateFactory = { _ ->
                val config = object : RecommenderSource() {
                    val recommendations = source {
                        recommender<TestOnlineProductRecommender>()
                        recommender<TestOnlineBrandRecommender>()
                    }
                }
                pageTemplate(config) { cfg, _ ->
                    flowSection(isRequiredForInteractivity = true) {
                        componentGroup(cfg.recommendations) {
                            val displayConfig = display(count = 2, width = ONE_QUARTER)
                            responsive(
                                mobileAndAbove = displayConfig,
                                tabletAndAbove = displayConfig,
                                desktopAndAbove = displayConfig,
                                xLargeAndAbove = displayConfig,
                            )
                        }
                    }
                }
            },
        )

        val explicitPageTemplate = run {
            val config = object : RecommenderSource() {
                val recommendations = source {
                    recommender<TestOnlineProductRecommender>()
                }
            }
            pageTemplate(config) { cfg, _ ->
                flowSection(isRequiredForInteractivity = true) {
                    componentGroup(cfg.recommendations) {
                        val displayConfig = display(count = 1, width = ONE_QUARTER)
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

        val viewLayout = testRetailer.inSession {
            layoutCompiler.getSDUIPage(
                identifier = "test",
                request = CartPageLayoutRequest(),
                pageTemplate = explicitPageTemplate,
            )
        }

        val components = viewLayout.content.flatMap { section ->
            section.layoutSection?.components ?: section.columnSection?.components ?: listOf()
        }
        assertThat(components).hasSize(1)
        assertThat(components.map { it.loggingData?.componentName }).containsExactly("ProductRecommender1")
    }

    @Test
    fun `PageTemplate logs product and brand impressions`() {
        onlineRecommenderFixture.productToken = product.token.id
        onlineRecommenderFixture.brandToken = brand.token.id

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineProductRecommender::class, TestOnlineBrandRecommender::class),
            pageTemplateFactory = { _ ->
                val config = object : RecommenderSource() {
                    val recommendations = source {
                        recommender<TestOnlineProductRecommender>()
                        recommender<TestOnlineBrandRecommender>()
                    }
                }
                pageTemplate(config) { cfg, _ ->
                    flowSection(isRequiredForInteractivity = true) {
                        componentGroup(cfg.recommendations) {
                            val displayConfig = display(count = 2, width = ONE_QUARTER)
                            responsive(
                                mobileAndAbove = displayConfig,
                                tabletAndAbove = displayConfig,
                                desktopAndAbove = displayConfig,
                                xLargeAndAbove = displayConfig,
                            )
                        }
                    }
                }
            },
        )

        testRetailer.inSession {
            layoutCompiler.getSDUIPage(identifier = "test", request = CartPageLayoutRequest())
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()
        assertThat(productImpressions.map { it.productToken }).contains(product.token.id)

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).isNotEmpty()
        assertThat(brandImpressions.map { it.brandToken }).contains(brand.token.id)
    }

    @Test
    fun `producer based layout compiler works`() {
        val recommender = TestLayoutRecommenderImpl("test1", listOf("test")).injected()
        val layoutCompiler = createTestLayoutCompiler(listOf(recommender))

        val elements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        assertThat(elements).hasSize(1)
        assertThat(elements[0].onClickEventName).isEqualTo("test1")
    }

    @Test
    fun `logged out users will be able to see global elements`() {
        val loggedOutRetailer = anonymousUserTesterFactory.create()
        val recommender = TestLayoutRecommenderImpl("test1", listOf("test")).injected()
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(recommender),
            globalRecommender = listOf(globalRecommender),
        )

        val elements = loggedOutRetailer.inSession {
            layoutCompiler.generateElements(GLOBAL)
            layoutCompiler.getLayoutElements(GLOBAL)
        }
        assertThat(elements).hasSize(1)
        assertThat(elements[0].onClickEventName).isEqualTo("test_global")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `different badges and impression ids supported for the same product in different carousels`() {
        val oldProduct = testSetupHelper.createProductForBrand(brand.token)
        clock.advance(31, TimeUnit.DAYS)
        val newProducts = (0..4).map {
            testSetupHelper.createProductForBrand(brand.token)
        }

        val recommendedProducts = newProducts.subList(0, 4)
            .plus(oldProduct)

        val recommenderWithOverrideBadgeScope = TestLayoutRecommenderImpl(
            "test1",
            recommendedProducts.map { it.token.id },
            elementType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            minTileOverride = 1,
            badgeRenderingConfigOverride = LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS,
            recommenderClassNameOverride = "RecommenderWithOverrideBadgeScope",
        ).injected()

        val anotherRecommender = TestLayoutRecommenderImpl2(
            "test2",
            recommendedProducts.map { it.token.id },
            elementType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            minTileOverride = 1,
            badgeRenderingConfigOverride = LegacyRenderingConfig.DISCOVER,
            recommenderClassNameOverride = "AnotherRecommender",
        ).injected()

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(recommenderWithOverrideBadgeScope, anotherRecommender),
        )

        val layoutElements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        val element1 = layoutElements.first { it.onClickEventName == "test1" }

        val newProductToken = recommendedProducts.first().token
        with(element1) {
            assertThat(layoutElementData.map { it.productWithBrandTileProductToken })
                .containsExactlyInAnyOrderElementsOf(recommendedProducts.map { it.token.id })
            assertThat(
                layoutElementData.single { it.productWithBrandTileProductToken == newProductToken.id }
                    .leanProductWithBrandTile!!
                    .product!!
                    .badgeList!!
                    .badges,
            ).isEmpty()
        }

        val element2 = layoutElements.first { it.onClickEventName == "test2" }

        with(element2) {
            assertThat(layoutElementData.map { it.productWithBrandTileProductToken })
                .containsExactlyInAnyOrderElementsOf(recommendedProducts.map { it.token.id })
            assertThat(
                layoutElementData.single { it.productWithBrandTileProductToken == newProductToken.id }
                    .leanProductWithBrandTile!!
                    .product!!
                    .badgeList!!
                    .badges.map { it.type },
            ).isEqualTo(listOf(Badge.BadgeType.NEW_BADGE))
        }

        val impressionId1 = element1
            .layoutElementData.single { it.productWithBrandTileProductToken == newProductToken.id }
            .leanProductWithBrandTile!!
            .product!!
            .product!!
            .impressionId

        val impressionId2 = element2
            .layoutElementData.single { it.productWithBrandTileProductToken == newProductToken.id }
            .leanProductWithBrandTile!!
            .product!!
            .product!!
            .impressionId

        assertThat(impressionId1).isNotEqualTo(impressionId2)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `respects rpc product impression ids and generates others when missing`() {
        val product1 = testSetupHelper.createProductForBrand(brand.token)
        val product2 = testSetupHelper.createProductForBrand(brand.token)
        val product3 = testSetupHelper.createProductForBrand(brand.token)

        val allProducts = listOf(product1, product2, product3)
        val allTokens = allProducts.map { it.token.id }

        // Recommender 1: doesn't populate rpcProducts at all
        val recommenderWithoutRpcProducts = TestLayoutRecommenderImpl(
            onClickEventName = "test1",
            tokens = allTokens,
            elementType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            minTileOverride = 1,
            recommenderClassNameOverride = "RecommenderWithoutRpcProducts",
            rpcProducts = listOf(),
        ).injected()

        // Recommender 2: populates rpcProducts but all have null productCandidateId
        val recommenderWithNullImpressionIds = TestLayoutRecommenderImpl2(
            onClickEventName = "test2",
            tokens = allTokens,
            elementType = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            minTileOverride = 1,
            recommenderClassNameOverride = "RecommenderWithNullImpressionIds",
            rpcProducts = allTokens.map { token ->
                RpcProduct(
                    token = token,
                    productCandidateId = null,
                )
            },
        ).injected()

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(
                recommenderWithoutRpcProducts,
                recommenderWithNullImpressionIds,
            ),
        )

        val layoutElements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val element1 = layoutElements.first { it.onClickEventName == "test1" }
        val element2 = layoutElements.first { it.onClickEventName == "test2" }

        // Collect all impression IDs from all elements
        val allImpressionIds = mutableSetOf<String>()

        // Element 1: All impression IDs should be generated (since rpcProducts is empty)
        val element1ImpressionIds = element1.layoutElementData.map {
            it.leanProductWithBrandTile!!.product!!.product!!.impressionId!!
        }
        assertThat(element1ImpressionIds).hasSize(3)
        allImpressionIds.addAll(element1ImpressionIds)

        // Element 2: All impression IDs should be generated (since all productCandidateId are null)
        val element2ImpressionIds = element2.layoutElementData.map {
            it.leanProductWithBrandTile!!.product!!.product!!.impressionId!!
        }
        assertThat(element2ImpressionIds).hasSize(3)
        allImpressionIds.addAll(element2ImpressionIds)

        // Verify all impression IDs are unique
        assertThat(allImpressionIds).hasSize(6) // 3 products x 2 carousels
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `generates brand impression ids for all brand tiles`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()

        val allBrands = listOf(brand1, brand2, brand3)
        val allTokens = allBrands.map { it.token.id }

        val brandRecommender = TestBrandLayoutRecommenderImpl(
            onClickEventName = "test1",
            tokens = allTokens,
            brandsByToken = mapOf(
                brand1.token.id to LeanProductTile.Brand(
                    token = brand1.token.id,
                    name = brand1.name,
                ),
                brand2.token.id to LeanProductTile.Brand(
                    token = brand2.token.id,
                    name = brand2.name,
                ),
                brand3.token.id to LeanProductTile.Brand(
                    token = brand3.token.id,
                    name = brand3.name,
                ),
            ),
            elementType = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
            minTileOverride = 1,
            recommenderClassNameOverride = "RecommenderWithPartialImpressionIds",
        ).injected()

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(
                brandRecommender,
            ),
        )

        val layoutElements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val elementData = layoutElements.first { it.onClickEventName == "test1" }.layoutElementData

        val brandImpressionIds = elementData.map { it.brandTile?.impressionId }
        assertThat(brandImpressionIds).allSatisfy { !it.isNullOrBlank() }
        assertThat(brandImpressionIds).doesNotHaveDuplicates()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `same brand in different carousels gets unique impression ids per carousel`() {
        val brand1 = testSetupHelper.createBrand()

        val recommender1 = TestBrandLayoutRecommenderImpl(
            onClickEventName = "carousel1",
            tokens = listOf(brand1.token.id),
            brandsByToken = mapOf(
                brand1.token.id to LeanProductTile.Brand(
                    token = brand1.token.id,
                    name = brand1.name,
                ),
            ),
            elementType = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
            minTileOverride = 1,
            recommenderClassNameOverride = "Recommender1",
        ).injected()
        val recommender2 = TestBrandLayoutRecommenderImpl2(
            onClickEventName = "carousel2",
            tokens = listOf(brand1.token.id),
            brandsByToken = mapOf(
                brand1.token.id to LeanProductTile.Brand(
                    token = brand1.token.id,
                    name = brand1.name,
                ),
            ),
            elementType = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
            minTileOverride = 1,
            recommenderClassNameOverride = "Recommender2",
        ).injected()

        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(recommender1, recommender2),
        )

        val layoutElements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val carousel1ImpressionId = layoutElements.first { it.onClickEventName == "carousel1" }
            .layoutElementData.first().brandTile?.impressionId
        val carousel2ImpressionId = layoutElements.first { it.onClickEventName == "carousel2" }
            .layoutElementData.first().brandTile?.impressionId

        assertThat(carousel1ImpressionId).isNotBlank()
        assertThat(carousel2ImpressionId).isNotBlank()
        assertThat(carousel1ImpressionId).isNotEqualTo(carousel2ImpressionId)
    }

    @Test
    fun `online component recommender logs product impressions`() {
        onlineRecommenderFixture.productToken = product.token.id
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineProductRecommender::class),
        )

        testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()
        assertThat(productImpressions.map { it.productToken }).contains(product.token.id)
    }

    @Test
    fun `online component recommender logs brand impressions`() {
        onlineRecommenderFixture.brandToken = brand.token.id
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineBrandRecommender::class),
        )

        testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).isNotEmpty()
        assertThat(brandImpressions.map { it.brandToken }).contains(brand.token.id)
    }

    @Test
    fun `same brand in different online component recommenders logs separate brand impressions`() {
        onlineRecommenderFixture.brandToken = brand.token.id
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineBrandRecommender::class, TestOnlineBrandRecommender2::class),
        )

        testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(2)
        assertThat(brandImpressions.map { it.brandToken }).containsOnly(brand.token.id)
    }

    @Test
    fun `same product in different online component recommenders logs separate product impressions`() {
        onlineRecommenderFixture.productToken = product.token.id
        val layoutCompiler = createTestLayoutCompiler(
            identifierBasedRecommenders = listOf(),
            producerRecommenderClasses = listOf(TestOnlineProductRecommender::class, TestOnlineProductRecommender2::class),
        )

        testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(2)
        assertThat(productImpressions.map { it.productToken }).containsOnly(product.token.id)
    }

    @Test
    fun `Update layout element producer will have recommenders name info`() {
        val recommender = TestLayoutRecommenderImpl("test1", listOf("test")).injected()
        val layoutCompiler = createTestLayoutCompiler(listOf(recommender))

        val elements = testRetailer.inSession {
            layoutCompiler.getLayoutElements("test")
        }
        assertThat(elements).hasSize(1)
        val updateOrRemoveSpan = tracer.finishedSpans().first { span ->
            val resourceName = span.tags()["resource.name"].toString()
            resourceName.startsWith("UpdatedLayoutElementsProducer") ||
                resourceName.startsWith("UpdatedRecommenderDataProducer")
        }

        assertThat(updateOrRemoveSpan.tags()["recommenders"]).isEqualTo("testRecommender")
    }

    internal class InjectableLayoutCompiler @AssistedInject constructor(
        @Assisted private val displayPage: LayoutElement.DisplayPage,
        @Assisted private val identifierBasedRecommendersArg: List<IdentifierBasedLayoutRecommender>,
        @Assisted private val globalRecommendersArg: List<GlobalLayoutRecommender>,
        @Assisted private val regenerateSyncIfEmpty: Boolean,
        @Assisted private val producerRecommenderClasses: List<KClass<out ComponentRecommender<*, *>>>,
        @Nullable @Assisted private val pageTemplateFactory: ((LayoutCompilerContext) -> PageTemplate)?,
    ) : LayoutCompiler<TestLayoutRequest>(
        displayPage = displayPage,
        displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
        regenerateSyncIfEmpty = regenerateSyncIfEmpty,
    ) {
        override fun getIdentifierBasedRecommendersForCompiler(): List<IdentifierBasedLayoutRecommender> = identifierBasedRecommendersArg
        override fun getGlobalRecommendersForCompiler(): List<GlobalLayoutRecommender> = globalRecommendersArg

        override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
            val explicitPageTemplate = context.pageTemplate
            if (explicitPageTemplate != null) return explicitPageTemplate

            val factory = pageTemplateFactory
            if (factory != null) return factory(context)

            val recommenderClasses = buildList<KClass<out ComponentRecommender<*, *>>> {
                addAll(identifierBasedRecommendersArg.map { it::class })
                addAll(globalRecommendersArg.map { it::class })
                addAll(producerRecommenderClasses)
            }
            val source = object : RecommenderSource() {
                val all = dynamicSource(recommenderClasses)
            }
            return pageTemplate(source) { recs, _ ->
                stackSection(
                    isRequiredForInteractivity = false,
                    style = null,
                    rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
                ) {
                    componentGroup(recs.all)
                }
            }
        }
    }

    private interface LayoutCompilerFactory {
        fun create(
            displayPage: LayoutElement.DisplayPage,
            identifierBasedRecommendersArg: List<IdentifierBasedLayoutRecommender>,
            globalRecommendersArg: List<GlobalLayoutRecommender>,
            regenerateSyncIfEmpty: Boolean,
            producerRecommenderClasses: List<KClass<out ComponentRecommender<*, *>>>,
            pageTemplateFactory: ((LayoutCompilerContext) -> PageTemplate)?,
        ): InjectableLayoutCompiler
    }

    private fun createTestLayoutCompiler(
        identifierBasedRecommenders: List<IdentifierBasedLayoutRecommender>,
        globalRecommender: List<GlobalLayoutRecommender> = listOf(),
        producerRecommenderClasses: List<KClass<out ComponentRecommender<*, *>>> = listOf(),
        pageTemplateFactory: ((LayoutCompilerContext) -> PageTemplate)? = null,
    ): LayoutCompiler<TestLayoutRequest> {
        return layoutCompilerFactory.create(
            displayPage = CATEGORY_PAGE,
            identifierBasedRecommendersArg = identifierBasedRecommenders,
            globalRecommendersArg = globalRecommender,
            regenerateSyncIfEmpty = true,
            producerRecommenderClasses = producerRecommenderClasses,
            pageTemplateFactory = pageTemplateFactory,
        )
    }

    // Injects Guice dependencies (e.g., enricher) declared on the parent LayoutElementRecommender
    // class into a manually-constructed test recommender.
    private fun <T : IdentifierBasedLayoutRecommender> T.injected(): T = apply { injector.injectMembers(this) }

    private open class TestLayoutRecommenderImpl(
        private val onClickEventName: String,
        private val tokens: List<String>,
        private val elementType: LayoutElement.Type? = null,
        private val rpcProducts: List<RpcProduct> = listOf(),
        minTileOverride: Int? = null,
        filterContent: Boolean = true,
        populateTokenBasedLayoutData: Boolean = true,
        recommenderClassNameOverride: String? = "testRecommender",
        badgeRenderingConfigOverride: LegacyRenderingConfig? = null,
    ) : IdentifierBasedLayoutRecommender() {
        override val config = RecommenderConfig(
            shuffleTokens = true,
            minTileOverride = minTileOverride,
            filterContent = filterContent,
            populateTokenBasedLayoutData = populateTokenBasedLayoutData,
            recommenderClassNameOverride = recommenderClassNameOverride,
            badgeRenderingConfigOverride = badgeRenderingConfigOverride,
        )

        override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
            return listOf(
                LayoutElement(
                    identifier = identifier,
                    onClickEventName = onClickEventName,
                    tokens = tokens,
                    type = elementType,
                    rpcProducts = rpcProducts,
                ),
            )
        }
    }

    // The templated render path groups components by the recommender's concrete class, so two
    // recommenders used together on the same compiler must not share a class - use this for the
    // second of two recommenders used in a single test.
    private class TestLayoutRecommenderImpl2(
        onClickEventName: String,
        tokens: List<String>,
        elementType: LayoutElement.Type? = null,
        rpcProducts: List<RpcProduct> = listOf(),
        minTileOverride: Int? = null,
        filterContent: Boolean = true,
        populateTokenBasedLayoutData: Boolean = true,
        recommenderClassNameOverride: String? = "testRecommender",
        badgeRenderingConfigOverride: LegacyRenderingConfig? = null,
    ) : TestLayoutRecommenderImpl(
        onClickEventName,
        tokens,
        elementType,
        rpcProducts,
        minTileOverride,
        filterContent,
        populateTokenBasedLayoutData,
        recommenderClassNameOverride,
        badgeRenderingConfigOverride,
    )

    private open class TestBrandLayoutRecommenderImpl(
        private val onClickEventName: String,
        private val tokens: List<String>,
        private val elementType: LayoutElement.Type? = null,
        private val brandsByToken: Map<String, LeanProductTile.Brand> = mapOf(),
        minTileOverride: Int? = null,
        filterContent: Boolean = true,
        populateTokenBasedLayoutData: Boolean = true,
        recommenderClassNameOverride: String? = "testRecommender",
        badgeRenderingConfigOverride: LegacyRenderingConfig? = null,
    ) : IdentifierBasedLayoutRecommender() {
        override val config = RecommenderConfig(
            shuffleTokens = true,
            minTileOverride = minTileOverride,
            filterContent = filterContent,
            populateTokenBasedLayoutData = populateTokenBasedLayoutData,
            recommenderClassNameOverride = recommenderClassNameOverride,
            badgeRenderingConfigOverride = badgeRenderingConfigOverride,
        )

        override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
            return listOf(
                LayoutElement(
                    identifier = identifier,
                    onClickEventName = onClickEventName,
                    tokens = tokens,
                    type = elementType,
                    brandsByToken = brandsByToken,
                ),
            )
        }
    }

    // See TestLayoutRecommenderImpl2: use this for the second of two brand recommenders used
    // together in a single test.
    private class TestBrandLayoutRecommenderImpl2(
        onClickEventName: String,
        tokens: List<String>,
        elementType: LayoutElement.Type? = null,
        brandsByToken: Map<String, LeanProductTile.Brand> = mapOf(),
        minTileOverride: Int? = null,
        filterContent: Boolean = true,
        populateTokenBasedLayoutData: Boolean = true,
        recommenderClassNameOverride: String? = "testRecommender",
        badgeRenderingConfigOverride: LegacyRenderingConfig? = null,
    ) : TestBrandLayoutRecommenderImpl(
        onClickEventName,
        tokens,
        elementType,
        brandsByToken,
        minTileOverride,
        filterContent,
        populateTokenBasedLayoutData,
        recommenderClassNameOverride,
        badgeRenderingConfigOverride,
    )

    @Singleton
    internal class TestTimeoutRecommender @Inject constructor() : IdentifierBasedLayoutRecommender() {
        override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
            return listOf(
                LayoutElement(
                    onClickEventName = "test_timeout",
                ),
            )
        }

        override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
            @Suppress("ThreadSleepShouldBeReplacedWithClock")
            Thread.sleep(60001L)
            return layoutElement
        }
    }

    @Singleton
    internal class TestGlobalRecommender @Inject constructor() : GlobalLayoutRecommender() {
        override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
            return listOf(
                LayoutElement(
                    onClickEventName = "test_global",
                ),
            )
        }
    }
}

private object TestOnlineRecommendersModule : LayoutRecommendersModule() {
    override fun configure() {
        bindRecommendersFromSource<LayoutCompilerTest.InjectableLayoutCompiler>(
            listOf(
                TestOnlineProductRecommender::class,
                TestOnlineProductRecommender2::class,
                TestOnlineBrandRecommender::class,
                TestOnlineBrandRecommender2::class,
            ),
        )
        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(LayoutCompilerTest.InjectableLayoutCompiler::class)
                .to<TestOnlineViewLayoutProducerGraphImplementation>()
        }
    }
}

/**
 * Settable per-test state read by the four `TestOnline*Recommender` producer-graph nodes below.
 * Each is a real Guice singleton declared as a producer-graph node (see
 * [TestOnlineViewLayoutProducerGraph]), so it can't take per-test-method constructor args the way
 * a plain `OnlineComponentRecommender` test double used to — each test method resets the field(s)
 * it needs before compiling, so nothing leaks across test methods.
 */
@Singleton
internal class TestOnlineRecommenderFixture @Inject constructor() {
    var productToken: String = ""
    var brandToken: String = ""
}

@ProducerGraph
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(TestOnlineProductRecommender::class)
@Dependency(TestOnlineProductRecommender2::class)
@Dependency(TestOnlineBrandRecommender::class)
@Dependency(TestOnlineBrandRecommender2::class)
internal interface TestOnlineViewLayoutProducerGraph : ViewLayoutProducerGraph

@Singleton
internal class TestOnlineProductRecommender @Inject constructor(
    private val fixture: TestOnlineRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "ProductRecommender1")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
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
                    componentType = "PRODUCT_TILE_CAROUSEL",
                    componentName = getRecommenderClassName(),
                ),
                carouselComponent = CarouselComponent(
                    tiles = listOf(
                        Tile(
                            productWithBrandInfoTile = ProductWithBrandInfoTile(
                                product = LeanProductTile(
                                    product = LeanProductTile.LeanProduct(token = fixture.productToken),
                                ),
                                brand = BrandTile(token = "b_test_brand"),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}

// Templated rendering groups components by the recommender's concrete class, so a test that
// exercises two simultaneous online recommenders needs a genuinely distinct class per instance.
@Singleton
internal class TestOnlineProductRecommender2 @Inject constructor(
    private val fixture: TestOnlineRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "ProductRecommender2")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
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
                    componentType = "PRODUCT_TILE_CAROUSEL",
                    componentName = getRecommenderClassName(),
                ),
                carouselComponent = CarouselComponent(
                    tiles = listOf(
                        Tile(
                            productWithBrandInfoTile = ProductWithBrandInfoTile(
                                product = LeanProductTile(
                                    product = LeanProductTile.LeanProduct(token = fixture.productToken),
                                ),
                                brand = BrandTile(token = "b_test_brand"),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}

@Singleton
internal class TestOnlineBrandRecommender @Inject constructor(
    private val fixture: TestOnlineRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "BrandRecommender1")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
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
                    componentType = "SMALL_MAKER_TILE_CAROUSEL",
                    componentName = getRecommenderClassName(),
                ),
                carouselComponent = CarouselComponent(
                    tiles = listOf(
                        Tile(
                            brandTile = Tile.SduiBrandTile(
                                brand = BrandTile(token = fixture.brandToken),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}

@Singleton
internal class TestOnlineBrandRecommender2 @Inject constructor(
    private val fixture: TestOnlineRecommenderFixture,
) : ComponentProducerRecommender<RecommenderSeed>() {
    override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "BrandRecommender2")

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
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
                    componentType = "SMALL_MAKER_TILE_CAROUSEL",
                    componentName = getRecommenderClassName(),
                ),
                carouselComponent = CarouselComponent(
                    tiles = listOf(
                        Tile(
                            brandTile = Tile.SduiBrandTile(
                                brand = BrandTile(token = fixture.brandToken),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}
