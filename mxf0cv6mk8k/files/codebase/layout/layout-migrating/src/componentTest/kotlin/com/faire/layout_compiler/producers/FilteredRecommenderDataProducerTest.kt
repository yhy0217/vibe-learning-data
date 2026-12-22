package com.faire.layout_compiler.producers

import com.faire.brand.restrictions.BrandRestrictions
import com.faire.category.CategoryTree
import com.faire.category.FaireCategoryTreeProvider
import com.faire.category.navigation.ActiveCriteriaWithLinkedNodesProvider
import com.faire.category.navigation.FeaturedCategoryToHeaderMatcher
import com.faire.category.navigation.criteria.NavigationCriteriaEvaluator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.cache.FakeWireCache
import com.faire.core.cache.WireCache
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.UserSessionLocationProvider
import com.faire.layout.BrandForEnrichment
import com.faire.layout.CoreLayoutModule
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.localization.LocaleKey
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.restricted_products.RestrictedProductCandidate
import com.faire.restricted_products.RestrictedProductRule
import com.faire.restricted_products.rules.FilterRestrictionType
import com.faire.retailers.ApparelRetailerChecker
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.search.FakeSearchServiceClientModule
import com.faire.search.brands.BrandExclusionRule
import com.faire.search.brands.logging.BrandExclusionRulesHiddenResultsLogger
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.test.FaireTestRule
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class FilteredRecommenderDataProducerTest {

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
            FakeSearchServiceClientModule,
            FakeCaffeineProviderModule(),
            TestAudienceProfileLookupCacheModule,
            FakeAudienceProfileLookupModule,
            TestAudienceProfileDynamoModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<WireCache>().to<FakeWireCache>()
                    install(CoreLayoutModule)
                    install(TestActionScopedLayoutRetailerModule)
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<Transactor>().toInstance(FakeTransactor)

                    // Mock missing dependencies for FilteredRecommenderDataProducer
                    bind<BrandRestrictions>().toInstance(mockk(relaxed = true))
                    bind<FaireCategoryTreeProvider>().toInstance(mockk(relaxed = true))
                    bind<ActiveCriteriaWithLinkedNodesProvider>().toInstance(mockk(relaxed = true))
                    bind<FeaturedCategoryToHeaderMatcher>().toInstance(mockk(relaxed = true))
                    bind<BrandPreviewLocales>().toInstance(mockk(relaxed = true))
                    bind<UserSessionLocationProvider>().toInstance(mockk(relaxed = true))
                    bind<RecommendableBrandsFilter.DataLoader>().toInstance(mockk(relaxed = true))
                    bind<ApparelRetailerChecker>().toInstance(mockk(relaxed = true))
                    bind<RetailerZipCodeProtector>().toInstance(mockk(relaxed = true))
                    bind<RetailerBrandInsightsFetcher>().toInstance(mockk(relaxed = true))
                    bind<BrandExclusionRulesHiddenResultsLogger>().toInstance(mockk(relaxed = true))

                    // Configure LayoutElementTranslator to just return the input element (no translation)
                    val layoutElementTranslator = mockk<LayoutElementTranslator>()
                    every { layoutElementTranslator.translate(any()) } answers { firstArg() }
                    bind<LayoutElementTranslator>().toInstance(layoutElementTranslator)

                    // Bind collections that are missing
                    val navigationCriteriaEvaluators = mapOf<NavigationCriteriaKey, NavigationCriteriaEvaluator>()
                    bind(object : TypeLiteral<Map<NavigationCriteriaKey, NavigationCriteriaEvaluator>>() {}).toInstance(navigationCriteriaEvaluators)

                    val brandExclusionRuleFactories = setOf<BrandExclusionRule.Factory>()
                    bind(object : TypeLiteral<Set<BrandExclusionRule.Factory>>() {}).toInstance(brandExclusionRuleFactories)
                }
            },
        )
        .build()

    @Inject
    private lateinit var producer: FilteredRecommenderDataProducer

    @Test
    fun `producer filters out inactive brands from brand tiles`() {
        // Create active and inactive brands
        val activeBrandToken = "b_brand_active123".toToken<BRAND>()
        val inactiveBrandToken = "b_brand_inactive456".toToken<BRAND>()

        val activeBrand = LayoutBrand(
            token = activeBrandToken.id,
            active = true,
            name = "Active Brand",
            squaredImage = Image(token = "i_123"),
        )

        val inactiveBrand = LayoutBrand(
            token = inactiveBrandToken.id,
            active = false,
            name = "Inactive Brand",
            squaredImage = Image(token = "i_456"),
        )

        // Create recommender data with brand tiles
        val recommenderData = TestRecommenderData(
            identifier = "test_brand_carousel",
            recommenderClassName = "TestBrandRecommender",
            onClickEventName = null,
            recoveryKeys = listOf(BrandForEnrichment(token = activeBrandToken), BrandForEnrichment(token = inactiveBrandToken)),
            type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
        )

        // Create a simple RestrictedProductRule that doesn't filter anything
        val testRestrictedProductRule = object : RestrictedProductRule() {
            override fun isProductEligibleForExclusion(
                productCandidate: RestrictedProductCandidate,
            ): FilterRestrictionType {
                return FilterRestrictionType.DONT_FILTER
            }
            override fun shouldApplyRule(): Boolean = false
        }

        // Create simple test context
        val categoryTree = CategoryTree(
            LocaleKey.ENGLISH,
            listOf(),
            { listOf() },
            "test",
        )
        val context = object : UnimplementedLayoutCompilerContext() {
            override val navigationTree = categoryTree
            override val categoryTree = categoryTree
            override val retailerTokenOptional = null
            override val zipCodeProtectedBrands = setOf<Token<BRAND>>()
            override val brandExclusionRules = setOf<BrandExclusionRule>()
            override val retailer: LayoutRetailer? = null
        }

        val brandsByToken = mapOf(
            activeBrandToken to activeBrand,
            inactiveBrandToken to inactiveBrand,
        )

        // Call the producer
        val result = producer.produces(
            updatedRecommenderData = listOf(recommenderData),
            context = context,
            categoryTree = categoryTree,
            navigationTree = LayoutNavigationTreeProducer.NavigationTree(categoryTree),
            brandsByToken = brandsByToken,
            productAndBrandPairByToken = mapOf(),
            flashSaleAndBrandPairByToken = mapOf(),
            zipCodeProtectedBrands = ZipCodeProtectedBrandsProducer.ZipCodeProtectedBrands(setOf()),
            brandExclusionRules = setOf(),
            restrictedProductRule = testRestrictedProductRule,
        )

        // Verify that only the active brand remains
        assertThat(result).hasSize(1)
        val filteredRecommenderData = result.first() as RecommenderDataWithBrandTiles
        assertThat(filteredRecommenderData.effectiveBrandTokens(context)).containsExactly(activeBrandToken)
        assertThat(filteredRecommenderData.effectiveBrandTokens(context)).doesNotContain(inactiveBrandToken)
    }
}

data class TestRecommenderData(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override var recoveryKeys: List<BrandForEnrichment>,
    override val type: ComponentType?,
) : RecommenderDataWithBrandTiles
