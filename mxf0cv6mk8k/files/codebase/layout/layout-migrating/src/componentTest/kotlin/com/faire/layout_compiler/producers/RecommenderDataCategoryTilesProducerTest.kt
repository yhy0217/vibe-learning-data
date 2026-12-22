package com.faire.layout_compiler.producers

import com.faire.browse.util.BrowseCategoryUtil
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.category.PersonalizedCategoriesProvider
import com.faire.category.ShowroomCategoriesProvider
import com.faire.category.navigation.ActiveCriteriaWithLinkedNodesProvider
import com.faire.category.navigation.CachedNavigationTreeNodesProvider
import com.faire.category.navigation.FeaturedCategoryToHeaderMatcher
import com.faire.category.navigation.NavigationTreeCacheProviderModule
import com.faire.category.navigation.NavigationTreeService
import com.faire.category.navigation.criteria.NavigationCriteriaEvaluator
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.ActionScopedUserSessionLocationProvider
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.UserSessionLocationProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommender
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithCategoryTiles
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.layout_compiler.producers.LayoutNavigationTreeProducer.NavigationTree
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.retailers.ApparelRetailerChecker
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.test.FaireTestRule
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataCategoryTilesProducerTest {

    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            TestLayoutElementEnricherModule,
            DefaultSettingsModule(),
            MoneyModule,
            TestStringTranslatorModule,
            ActionScopedRequestInformationModule,
            ActionScopedHttpServletRequestModule,
            TestSessionDataProviderModule(),
            FakeCaffeineProviderModule(),
            TestAudienceProfileDynamoModule,
            TestAudienceProfileLookupCacheModule,
            FakeAudienceProfileLookupModule,
            NavigationTreeCacheProviderModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<Transactor>().toInstance(FakeTransactor)

                    install(TestActionScopedLayoutRetailerModule)

                    bind<ActionScopedOptional<RequestInformation>>().toInstance(mockk(relaxed = true))

                    bind<CategoryTreeService>().toInstance(mockk<CategoryTreeService>(relaxed = true))
                    bind<NavigationTreeService>().toInstance(mockk<NavigationTreeService>(relaxed = true))
                    bind<VisualNavCategoryTileResolver>().toInstance(mockk<VisualNavCategoryTileResolver>(relaxed = true))
                    bind<UrlFactory.Builder.Provider>().toInstance(mockk<UrlFactory.Builder.Provider>(relaxed = true))
                    bind<ShowroomCategoriesProvider>().toInstance(mockk<ShowroomCategoriesProvider>(relaxed = true))
                    // Settings and StringTranslator already bound by modules
                    bind<BrowseCategoryUtil>().toInstance(mockk<BrowseCategoryUtil>(relaxed = true))
                    bind<CategoryCtaLinkUtil>().toInstance(mockk<CategoryCtaLinkUtil>(relaxed = true))
                    bind<LayoutEntitiesProvider>().toInstance(mockk<LayoutEntitiesProvider>(relaxed = true))

                    // Secondary dependencies needed by NavigationTreeService and CategoryTreeService
                    bind<FeaturedCategoryToHeaderMatcher>().toInstance(mockk(relaxed = true))
                    bind<BrandPreviewLocales>().toInstance(mockk(relaxed = true))
                    bind<UserSessionLocationProvider>().toInstance(mockk(relaxed = true))
                    bind<ApparelRetailerChecker>().toInstance(mockk(relaxed = true))
                    bind<ActiveCriteriaWithLinkedNodesProvider>().toInstance(mockk(relaxed = true))
                    bind<PersonalizedCategoriesProvider>().toInstance(mockk(relaxed = true))
                    bind<CachedNavigationTreeNodesProvider>().toInstance(mockk(relaxed = true))

                    val navigationCriteriaEvaluators = mapOf<NavigationCriteriaKey, NavigationCriteriaEvaluator>()
                    bind(object : TypeLiteral<Map<NavigationCriteriaKey, NavigationCriteriaEvaluator>>() {}).toInstance(navigationCriteriaEvaluators)

                    // ActionScoped dependencies handled by modules
                    install(object : ActionScopedProviderModule() {
                        override fun configureProviders() {
                            bindProvider(
                                type = object : TypeLiteral<UserSessionLocation>() {},
                                providerType = ActionScopedUserSessionLocationProvider::class,
                            )
                        }
                    })

                    bind<LayoutElementTranslator>().toInstance(mockk(relaxed = true))
                }
            },
        )
        .build()

    @Inject
    private lateinit var producer: RecommenderDataCategoryTilesProducer

    @Test
    fun `produces category tiles for valid recommender data`() {
        val categoryKey1 = "category_1"
        val categoryKey2 = "category_2"
        val recoveryKeys = listOf(categoryKey1, categoryKey2)

        val recommenderData = TestRecommenderDataWithCategoryTiles(
            identifier = "test_category_carousel",
            recommenderClassName = "TestCategoryRecommender",
            onClickEventName = "category_click",
            recoveryKeys = recoveryKeys,
            textColor = "#000000",
        )

        val adjustedRecommenderData = listOf<RecommenderData>(recommenderData)
        val context = createLayoutCompilerContext()
        val categoryTree = createCategoryTree(recoveryKeys)
        val navigationTree = NavigationTree(categoryTree)

        val result = producer.produces(
            adjustedRecommenderData = adjustedRecommenderData,
            context = context,
            navigationTree = navigationTree,
        )

        assertThat(result).hasSize(2)
        assertThat(result).containsKeys(categoryKey1, categoryKey2)

        val categoryTile1 = result.getValue(categoryKey1)
        assertThat(categoryTile1.name).isNotEmpty()
        assertThat(categoryTile1.categoryPathIdentifier).isEqualTo(categoryKey1)
        assertThat(categoryTile1.ctaLink).isNotEmpty()
    }

    @Test
    fun `filters non-RecommenderDataWithCategoryTiles types`() {
        val nonCategoryRecommenderData = mockk<RecommenderData> {
            every { identifier } returns "test_non_category"
            every { recommenderClassName } returns "TestNonCategoryRecommender"
            every { onClickEventName } returns null
        }

        val adjustedRecommenderData = listOf(nonCategoryRecommenderData)
        val context = createLayoutCompilerContext()
        val categoryTree = createCategoryTree(listOf())
        val navigationTree = NavigationTree(categoryTree)

        val result = producer.produces(
            adjustedRecommenderData = adjustedRecommenderData,
            context = context,
            navigationTree = navigationTree,
        )

        assertThat(result).isEmpty()
    }

    private fun createLayoutCompilerContext(
        displayPage: LayoutElement.DisplayPage = LayoutElement.DisplayPage.HOMEPAGE,
    ): LayoutCompilerContext {
        val mockRecommender = mockk<LayoutElementRecommender> {
            every { populateTokenBasedLayoutData() } returns true
        }

        return mockk<LayoutCompilerContext> {
            every { retailerTokenOptional } returns "r_test_retailer".toToken<RETAILER>()
            every { requestId } returns "test_request_123"
            every { this@mockk.displayPage } returns displayPage
            every { platform } returns LayoutElement.Platform.WEB
            every { defaultContainerTileLimit } returns null
            every { recommenderByClassName } returns mapOf(
                "TestCategoryRecommender" to mockRecommender,
                "TestLargeCategoryRecommender" to mockRecommender,
            )
            every { requestInformation } returns mockk<RequestInformation>(relaxed = true)
            every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
                firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
            }
        }
    }

    private fun createCategoryTree(recoveryKeys: List<String>): CategoryTree {
        val categories = recoveryKeys.map { key ->
            createTestCategory(key, key.replace("_", " ").capitalize())
        }

        return mockk<CategoryTree> {
            every { findCategoryByPathIdentifier(any(), any()) } answers { pathId ->
                categories.firstOrNull { it.pathIdentifier == pathId.invocation.args[0] as String }
            }
            every { findPathCategoriesByPathIdentifier(any()) } answers { pathId ->
                val category = categories.firstOrNull { it.pathIdentifier == pathId.invocation.args[0] as String }
                if (category != null) listOf(category) else listOf()
            }
        }
    }

    private fun createTestCategory(pathIdentifier: String, name: String): Category {
        return Category(
            pathIdentifier = pathIdentifier,
            name = name,
            urlId = pathIdentifier.replace("|", "-"),
            images = listOf(createImage()),
        )
    }

    private fun createImage(): Image {
        return Image(
            token = "test_image_token",
            type = Image.Type.PRODUCT,
            url = "https://example.com/test-image.jpg",
            width = 200,
            height = 200,
            tags = listOf("square_category_image_tag"),
        )
    }
}

data class TestRecommenderDataWithCategoryTiles(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override var recoveryKeys: List<String>,
    override val textColor: String?,
    override val type: ComponentType = ComponentType.SMALL_CATEGORY_TILE,
) : RecommenderDataWithCategoryTiles
