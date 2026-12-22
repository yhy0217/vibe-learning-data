package com.faire.layout.actions

import com.faire.address.Country
import com.faire.badges.GuidepostSetting.PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.TRENDING_V2
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.RpcProduct
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.RenderableProductTileBadgesSection
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val SURFACE_PRODUCT_COUNT = 5
private const val CATNAV_CATEGORY_PATH = "women|apparel|outerwear"
private const val SEARCH_QUERY = "trending"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class LayoutActionTrendingBadgeTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var productBISignalsDynamoBackedDataProvider: ProductBISignalsDynamoBackedDataProvider

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create(lastOrderAt = clock.currentDateTime())
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(DiscoverSurface::class)
    fun `TRENDING_V2 badge - kill switch off does not display badge`(surface: DiscoverSurface) {
        val products = surface.seedProducts(this)
        markAsTrending(products)
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, false)

        assertThat(collectDisplayedTrendingBadgeCount(surface.fetchComponents(this))).isEqualTo(0)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(DiscoverSurface::class)
    fun `TRENDING_V2 badge - logged in retailer sees badge`(surface: DiscoverSurface) {
        val products = surface.seedProducts(this)
        markAsTrending(products)
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, true)

        assertThat(collectDisplayedTrendingBadgeCount(surface.fetchComponents(this))).isGreaterThan(0)
    }

    @Test
    fun `TRENDING_V2 badge survives the renderable tile adaptor on the home feed`() {
        markAsTrending(seedHomeFeedProducts())
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, true)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)

        val components = fetchHomeFeedComponents()

        assertThat(components).isNotEmpty()
        assertThat(components).allSatisfy { component ->
            with(component.tileWrapperComponent!!.tile!!) {
                assertThat(productTile).isNull()
                assertThat(renderableProductTile).isNotNull()
            }
        }
        val badges = collectRenderableTrendingBadges(components)
        assertThat(badges).isNotEmpty()
        assertThat(badges).allSatisfy { badge ->
            with(badge.standard!!) {
                assertThat(text!!.mobileAndAbove).isNotBlank()
                assertThat(style!!.backgroundColor!!.slateColor).isEqualTo(Color.TEXT_PRIMARY_INVERSE)
                assertThat(style!!.contentColor!!.slateColor).isEqualTo(Color.TEXT_PRIMARY)
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(DiscoverSurface::class)
    fun `TRENDING_V2 badge uses light background with dark text`(surface: DiscoverSurface) {
        val products = surface.seedProducts(this)
        markAsTrending(products)
        settingsMutator.writeSingleValue(PRODUCT_TILE_TRENDING_BADGE_ENABLED_260511, true)

        val badges = collectDisplayedTrendingBadges(surface.fetchComponents(this))
        assertThat(badges).isNotEmpty()
        assertThat(badges).allSatisfy { badge ->
            assertThat(badge.style?.backgroundColor).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE)
            assertThat(badge.style?.textColor).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        }
    }

    internal fun seedHomeFeedProducts(): List<Token<PRODUCT>> {
        val products = List(SURFACE_PRODUCT_COUNT) {
            val brand = testSetupHelper.createBrand(basedInCountry = Country.USA)
            testSetupHelper.createProductForBrand(brandToken = brand.token).token
        }
        searchServiceClient.addRecommendedRpcProducts(
            products.map { RpcProduct(token = it.id, productCandidateId = "id_$it") },
        )
        return products
    }

    internal fun seedCatNavProducts(): List<Token<PRODUCT>> {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA)
        val products = List(SURFACE_PRODUCT_COUNT) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                categories = listOf("women", "women|apparel", "women|apparel|outerwear"),
            ).token
        }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CATNAV_CATEGORY_PATH,
            filterKeys = listOf(),
            results = products,
        )
        return products
    }

    internal fun seedSearchProducts(): List<Token<PRODUCT>> {
        val brand = testSetupHelper.createBrand()
        val products = List(SURFACE_PRODUCT_COUNT) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = SEARCH_QUERY,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )
        return products.map { it.token }
    }

    internal fun fetchHomeFeedComponents(): List<Component> {
        val response = actionScopedRequestInformationProvider.asMobileClient(appVersion = "25.42.0") {
            retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        }
        return response.layoutComponents!!.components
    }

    internal fun fetchCatNavComponents(): List<Component> {
        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CATNAV_CATEGORY_PATH,
            pageNumber = 1L,
            pageSize = 10L,
        )
        return response.layoutComponents!!.components
    }

    internal fun fetchSearchComponents(): List<Component> {
        val response = retailerUserTester.getSearchPageSDUIFilteredComponents(
            query = SEARCH_QUERY,
            filterKeys = listOf(),
            pageNumber = 1L,
        )
        return response.layoutComponents!!.components
    }

    private fun markAsTrending(tokens: List<Token<PRODUCT>>) {
        dataProviderTester.insertIntoDynamo(
            productBISignalsDynamoBackedDataProvider,
            keyToValue = tokens.associateWith {
                ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry(isTrending = true)
            },
        )
    }

    private fun collectDisplayedTrendingBadgeCount(components: List<Component>): Int {
        return components.count { component ->
            val tile = component.tileWrapperComponent?.tile ?: return@count false
            val badges = tile.productTile?.product?.badgeList?.badges
                ?: tile.productWithBrandInfoTile?.product?.badgeList?.badges
                ?: listOf()
            badges.any { it.type == TRENDING_V2 && it.displayToUser == true }
        }
    }

    private fun collectDisplayedTrendingBadges(components: List<Component>): List<Badge> {
        return components.flatMap { component ->
            val tile = component.tileWrapperComponent?.tile ?: return@flatMap listOf()
            val badges = tile.productTile?.product?.badgeList?.badges
                ?: tile.productWithBrandInfoTile?.product?.badgeList?.badges
                ?: listOf()
            badges.filter { it.type == TRENDING_V2 && it.displayToUser == true }
        }
    }

    private fun collectRenderableTrendingBadges(
        components: List<Component>,
    ): List<RenderableProductTileBadgesSection.ProductTileBadge> {
        return components.flatMap { component ->
            val renderableTile = component.tileWrapperComponent?.tile?.renderableProductTile
                ?: return@flatMap listOf()
            renderableTile.badges?.badges.orEmpty().filter { it.analyticsString == TRENDING_V2.name }
        }
    }

    /**
     * Layout-action surfaces whose request scope is in [com.faire.scope.LegacyBadgeRenderingConfig.DISCOVER_BADGE_SCOPE]
     * (or one of its supersets). These are the surfaces eligible to display TRENDING_V2 and other
     * DISCOVER-only badges. Add new surfaces here when they become available; per-badge tests in this
     * class reuse the same list so new badge tests do not need to redefine it.
     */
    internal enum class DiscoverSurface {
        HOME_FEED {
            override fun seedProducts(test: LayoutActionTrendingBadgeTest): List<Token<PRODUCT>> = test.seedHomeFeedProducts()
            override fun fetchComponents(test: LayoutActionTrendingBadgeTest): List<Component> = test.fetchHomeFeedComponents()
        },
        CATNAV {
            override fun seedProducts(test: LayoutActionTrendingBadgeTest): List<Token<PRODUCT>> = test.seedCatNavProducts()
            override fun fetchComponents(test: LayoutActionTrendingBadgeTest): List<Component> = test.fetchCatNavComponents()
        },
        SEARCH {
            override fun seedProducts(test: LayoutActionTrendingBadgeTest): List<Token<PRODUCT>> = test.seedSearchProducts()
            override fun fetchComponents(test: LayoutActionTrendingBadgeTest): List<Component> = test.fetchSearchComponents()
        }, ;

        abstract fun seedProducts(test: LayoutActionTrendingBadgeTest): List<Token<PRODUCT>>
        abstract fun fetchComponents(test: LayoutActionTrendingBadgeTest): List<Component>
    }
}
