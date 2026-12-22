package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeSetting.PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.VALENTINES_DAY_SHOP_VISIBILITY_261117
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout.browse_landing_page.BrowseTabTopGridBrandUpdatesBadgeResolver
import com.faire.layout.browse_landing_page.BrowseTabTopGridCardBuilder
import com.faire.layout.browse_landing_page.BrowseTabTopGridInsightImageResolver
import com.faire.layout.server_driven_ui_converters.utils.BrandInsightsTierFormatter
import com.faire.layout.server_driven_ui_converters.utils.BrandUpdatesTier
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.localization.StringTranslator
import com.faire.navigation.NavigationDataClassMapper
import com.faire.navigation.ValentinesDayShopAssignmentRecorderFixtures
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigationCard
import com.faire.proto.data.NavigationCardComponent
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationTextWithImageLink
import com.faire.proto.data.NavigationVisibility
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateCardInformation
import com.faire.proto.retailer.RetailerBrandUpdatesResponse.BrandUpdateInformation
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTopGridProducerRecommenderTest {
    private val browseTabTopGridCardBuilder = mockk<BrowseTabTopGridCardBuilder>(relaxed = true)
    private val navigationDataClassMapper = mockk<NavigationDataClassMapper>()
    private val retailerBrandInsightsFetcher = mockk<RetailerBrandInsightsFetcher>(relaxed = true)
    private val brandInsightsTierFormatter = mockk<BrandInsightsTierFormatter>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>()
    private val valentinesDayShopAssignmentRecorder =
        ValentinesDayShopAssignmentRecorderFixtures.create(settings = settings)

    init {
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = any(),
                requestId = any(),
                pageSize = any(),
                insightTypes = any(),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (listOf<BrandUpdateInformation>() to null)
        every { retailerBrandInsightsFetcher.getUnseenUpdatesCount(any(), any()) } returns 0L
        every { brandInsightsTierFormatter.classify(any()) } answers {
            val count = firstArg<Int>()
            when {
                count <= 0 -> null
                count <= 5 -> BrandUpdatesTier.Low
                else -> BrandUpdatesTier.TierPlus(threshold = 5)
            }
        }
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }
        every { settings.get(any<Token<RETAILER>>(), PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER) } returns listOf()
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns false
    }

    private val browseTabTopGridInsightImageResolver = BrowseTabTopGridInsightImageResolver(retailerBrandInsightsFetcher)
    private val browseTabTopGridBrandUpdatesBadgeResolver = BrowseTabTopGridBrandUpdatesBadgeResolver(
        retailerBrandInsightsFetcher = retailerBrandInsightsFetcher,
        brandInsightsTierFormatter = brandInsightsTierFormatter,
        stringTranslator = stringTranslator,
    )

    private val entriesProducer = BrowseTabTopGridEntriesProducer(
        browseTabTopGridCardBuilder = browseTabTopGridCardBuilder,
        navigationDataClassMapper = navigationDataClassMapper,
        valentinesDayShopAssignmentRecorder = valentinesDayShopAssignmentRecorder,
        discoverySpeedBundleH127XpResolver = discoverySpeedBundleH127XpResolver,
    )
    private val brandUpdatesImageProducer =
        BrowseTabTopGridBrandUpdatesImageProducer(browseTabTopGridInsightImageResolver)
    private val brandUpdatesBadgeProducer =
        BrowseTabTopGridBrandUpdatesBadgeProducer(browseTabTopGridBrandUpdatesBadgeResolver)
    private val faireSourceImageProducer =
        BrowseTabTopGridFaireSourceImageProducer(browseTabTopGridInsightImageResolver)

    private val recommender = BrowseTabTopGridProducerRecommender(
        browseTabTopGridInsightImageResolver = browseTabTopGridInsightImageResolver,
        browseTabTopGridBrandUpdatesBadgeResolver = browseTabTopGridBrandUpdatesBadgeResolver,
        browseTabTileGridUtils = BrowseTabTileGridUtilsTestFactory.create(
            visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>(relaxed = true),
        ),
    )

    private val testRetailerToken: Token<RETAILER> = "r_test".toToken<RETAILER>()

    @Test
    fun `produces returns null when session data has no retailer`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null
        val context = compilerContext(session = session)

        val result = produceTopGrid(context)

        assertThat(result).isNull()
    }

    @Test
    fun `produces drops the Valentine's on-view assignment and records nothing outside the peak window`() {
        stubCardWithHiddenValentinesTile()

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(
            entry("bestsellers", listOf()),
            entry("sale", listOf("SALE_SETTING")),
        )
        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<Token<RETAILER>>(), VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `produces records and keeps the Valentine's on-view assignment during the Valentine's peak window`() {
        every { settings.get(testRetailerToken, PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER) } returns
            listOf(CategoryPathIdentifiers.VALENTINES_DAY_SHOP)
        stubCardWithHiddenValentinesTile()

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(
            entry("bestsellers", listOf()),
            entry("sale", listOf("SALE_SETTING", VALENTINES_DAY_SHOP_VISIBILITY_261117.name)),
        )
        verify(exactly = 1) {
            settings.getAndRecordAssignment(testRetailerToken, VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `produces does not record without a retailer`() {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns null

        produceTopGrid(compilerContext(session = session))

        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<Token<RETAILER>>(), VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `produces keeps visible tiles and drops hidden ones`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "v1", text = "Bestsellers", url = "/category/Bestsellers"),
                hiddenComponent(uniqueId = "h1"),
                visibleTextWithImage(uniqueId = "v2", text = "Sale", url = "/category/Sale"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles).hasSize(2)
        assertThat(result.tiles.map { it.displayText }).containsExactly("Bestsellers", "Sale")
    }

    @Test
    fun `produces attaches a visible tile's identifiersForAssignment to that tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                visibleTextWithImage(
                    uniqueId = "local",
                    text = "Local",
                    url = "/category/Local",
                    identifiersForAssignment = listOf("TEST_SETTING_NAME"),
                ),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(
            entry("bestsellers", listOf()),
            entry("local", listOf("TEST_SETTING_NAME")),
        )
    }

    @Test
    fun `produces moves a hidden tile's identifiersForAssignment onto the next visible tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                hiddenComponent(uniqueId = "local", identifiersForAssignment = listOf("TEST_SETTING_NAME")),
                visibleTextWithImage(
                    uniqueId = "sale",
                    text = "Sale",
                    url = "/category/Sale",
                    identifiersForAssignment = listOf("SALE_SETTING"),
                ),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(
            entry("bestsellers", listOf()),
            entry("sale", listOf("SALE_SETTING", "TEST_SETTING_NAME")),
        )
    }

    @Test
    fun `produces moves a trailing hidden tile's identifiersForAssignment onto the last visible tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                visibleTextWithImage(uniqueId = "sale", text = "Sale", url = "/category/Sale"),
                hiddenComponent(uniqueId = "local", identifiersForAssignment = listOf("TEST_SETTING_NAME")),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(
            entry("bestsellers", listOf()),
            entry("sale", listOf("TEST_SETTING_NAME")),
        )
    }

    @Test
    fun `produces treats a visible component without a renderable link like a hidden one`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                NavigationCardComponent(
                    uniqueIdentifier = "no_link",
                    navigationComponent = NavigationComponent(
                        uniqueIdentifier = "no_link",
                        visibility = NavigationVisibility.VISIBLE,
                        identifiersForAssignment = listOf("TEST_SETTING_NAME"),
                    ),
                ),
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(entry("bestsellers", listOf("TEST_SETTING_NAME")))
    }

    @Test
    fun `produces deduplicates setting assignments carried onto the same tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                hiddenComponent(uniqueId = "tile_a", identifiersForAssignment = listOf("TEST_SETTING_NAME")),
                hiddenComponent(uniqueId = "tile_b", identifiersForAssignment = listOf("TEST_SETTING_NAME")),
                visibleTextWithImage(
                    uniqueId = "bestsellers",
                    text = "Bestsellers",
                    url = "/category/Bestsellers",
                    identifiersForAssignment = listOf("TEST_SETTING_NAME"),
                ),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.settingsByTile()).containsExactly(entry("bestsellers", listOf("TEST_SETTING_NAME")))
    }

    @Test
    fun `produces keeps a tile past the collapsed window's settings on that tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = (1..6).map { index ->
                visibleTextWithImage(uniqueId = "v$index", text = "T$index", url = "/c/$index")
            } + visibleTextWithImage(
                uniqueId = "v7",
                text = "T7",
                url = "/c/7",
                identifiersForAssignment = listOf("SETTING_PAST_WINDOW"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        val settingsByTile = result!!.settingsByTile()
        assertThat(settingsByTile["v7"]).containsExactly("SETTING_PAST_WINDOW")
        assertThat(settingsByTile.filterKeys { it != "v7" }.values).allMatch { it.isEmpty() }
    }

    @Test
    fun `produces moves a hidden tile past the collapsed window onto the visible tile that follows it`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = (1..6).map { index ->
                visibleTextWithImage(uniqueId = "v$index", text = "T$index", url = "/c/$index")
            } + hiddenComponent(
                uniqueId = "hidden_past_window",
                identifiersForAssignment = listOf("HIDDEN_SETTING_PAST_WINDOW"),
            ) + visibleTextWithImage(uniqueId = "v7", text = "T7", url = "/c/7"),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        val settingsByTile = result!!.settingsByTile()
        assertThat(settingsByTile["v7"]).containsExactly("HIDDEN_SETTING_PAST_WINDOW")
        assertThat(settingsByTile.filterKeys { it != "v7" }.values).allMatch { it.isEmpty() }
    }

    @Test
    fun `produces keeps local in the collapsed window and faire_source behind show more`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns
            entryPointCard(faireSourceAssignment = listOf("FAIRE_SOURCE_MOBILE_BROWSE"))

        val result = produceTopGrid(retailerCompilerContext()) as BrowseTabTopGridUpdatedData

        with(result) {
            assertThat(tiles.map { it.identifier }).containsExactly(
                "bestsellers",
                "trending_products",
                "local",
                "new_brands",
                "new_products",
                "sale_hub",
                "faire_source",
            )
            assertThat(settingsByTile()["faire_source"]).containsExactly("FAIRE_SOURCE_MOBILE_BROWSE")
        }
    }

    @Test
    fun `produces moves a hidden faire_source's settings onto the last visible tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns
            entryPointCard(faireSourceVisible = false, faireSourceAssignment = listOf("FAIRE_SOURCE_MOBILE_BROWSE"))

        val result = produceTopGrid(retailerCompilerContext()) as BrowseTabTopGridUpdatedData

        assertThat(result.tiles.map { it.identifier }).containsExactly(
            "bestsellers",
            "trending_products",
            "local",
            "new_brands",
            "new_products",
            "sale_hub",
        )
        assertThat(result.settingsByTile()["sale_hub"]).containsExactly("FAIRE_SOURCE_MOBILE_BROWSE")
    }

    @Test
    fun `produces returns null when no visible tiles came back`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(hiddenComponent(uniqueId = "h1")),
        )

        val result = produceTopGrid(retailerCompilerContext())

        assertThat(result).isNull()
    }

    @Test
    fun `produces overrides brand_updates image with top brand insight image when present`() {
        val defaultImage = Image(url = "https://cdn.test/default.png")
        val insightImage = Image(url = "https://cdn.test/insight.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(
                    uniqueId = "brand_updates",
                    text = "Brand Updates",
                    url = "/brands/updates",
                    image = defaultImage,
                ),
            ),
        )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = any(),
                requestId = any(),
                pageSize = any(),
                insightTypes = any(),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (
            listOf(
                BrandUpdateInformation(
                    productTiles = listOf(LeanProductTile(bestImage = insightImage)),
                ),
            ) to null
            )
        every { retailerBrandInsightsFetcher.getUnseenUpdatesCount(any(), any()) } returns 0L

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().image).isEqualTo(insightImage)
    }

    @Test
    fun `produces keeps default brand_updates image when retailer has no insights`() {
        val defaultImage = Image(url = "https://cdn.test/default.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(
                    uniqueId = "brand_updates",
                    text = "Brand Updates",
                    url = "/brands/updates",
                    image = defaultImage,
                ),
            ),
        )
        // Default insight stubs in init{} return empty + count 0.

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().image).isEqualTo(defaultImage)
    }

    @Test
    fun `produces attaches unseen-updates count to brand_updates tile`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "brand_updates", text = "Brand Updates", url = "/brands/updates"),
            ),
        )
        every { retailerBrandInsightsFetcher.getUnseenUpdatesCount(any(), any()) } returns 6

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().overlayText).isEqualTo("5+")
    }

    @Test
    fun `produces leaves overlayText null when there are zero unseen updates`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "brand_updates", text = "Brand Updates", url = "/brands/updates"),
            ),
        )
        every { retailerBrandInsightsFetcher.getUnseenUpdatesCount(any(), any()) } returns 0L

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().overlayText).isNull()
    }

    @Test
    fun `produces does not invoke brand insights fetcher for non-brand_updates tiles`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().overlayText).isNull()
    }

    @Test
    fun `produces overrides faire_source image with top Faire Source insight product image when present`() {
        val defaultImage = Image(url = "https://cdn.test/default.png")
        val insightImage = Image(url = "https://cdn.test/faire-source-product.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(
                    uniqueId = "faire_source",
                    text = "Faire Source",
                    url = "/faire-source",
                    image = defaultImage,
                ),
            ),
        )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = any(),
                requestId = any(),
                pageSize = any(),
                insightTypes = setOf(InsightType.NEW_TO_FAIRE_SOURCE),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (
            listOf(
                BrandUpdateInformation(
                    productTiles = listOf(LeanProductTile(bestImage = insightImage)),
                ),
            ) to null
            )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().image).isEqualTo(insightImage)
    }

    @Test
    fun `produces falls back to brand profile image for faire_source when no product tile image exists`() {
        val defaultImage = Image(url = "https://cdn.test/default.png")
        val profileImage = Image(url = "https://cdn.test/brand-profile.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(
                    uniqueId = "faire_source",
                    text = "Faire Source",
                    url = "/faire-source",
                    image = defaultImage,
                ),
            ),
        )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = any(),
                requestId = any(),
                pageSize = any(),
                insightTypes = setOf(InsightType.NEW_TO_FAIRE_SOURCE),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (
            listOf(
                BrandUpdateInformation(
                    productTiles = listOf(),
                    cardInformation = BrandUpdateCardInformation(brandProfileImage = profileImage),
                ),
            ) to null
            )

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().image).isEqualTo(profileImage)
    }

    @Test
    fun `produces keeps default faire_source image when retailer has no Faire Source insights`() {
        val defaultImage = Image(url = "https://cdn.test/default.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(
                    uniqueId = "faire_source",
                    text = "Faire Source",
                    url = "/faire-source",
                    image = defaultImage,
                ),
            ),
        )
        // Default stub in init{} returns empty list for all insightTypes — no override needed.

        val result = produceTopGrid(retailerCompilerContext()) as? BrowseTabTopGridUpdatedData

        assertThat(result!!.tiles.single().image).isEqualTo(defaultImage)
    }

    @Test
    fun `produces returns tiles when the request is iOS`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext(isAndroidApp = false))

        assertThat(result).isNotNull()
    }

    @Test
    fun `produces returns tiles when the request is neither iOS nor Android`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns testRetailerToken
        val request = mockk<RequestInformation>(relaxed = true)
        every { request.isAndroidApp } returns false
        every { request.isIosApp } returns false
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = request
            override val navigationTree: CategoryTree = mockk(relaxed = true)
        }

        val result = produceTopGrid(context)

        assertThat(result).isNotNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `produces applies insights to every matching tile with discovery speed off and on`(
        isDiscoverySpeedEnabled: Boolean,
    ) {
        val brandUpdatesImage = Image(url = "https://cdn.test/brand-updates-insight.png")
        val faireSourceImage = Image(url = "https://cdn.test/faire-source-insight.png")
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                hiddenComponent(uniqueId = "hidden_before", identifiersForAssignment = listOf("HIDDEN_A")),
                visibleTextWithImage(
                    uniqueId = "brand_updates",
                    text = "Brand Updates",
                    url = "/brands/updates",
                    identifiersForAssignment = listOf("BU_SETTING"),
                ),
                visibleTextWithImage(
                    uniqueId = "faire_source",
                    text = "Faire Source",
                    url = "/faire-source",
                ),
                visibleTextWithImage(
                    uniqueId = "brand_updates",
                    text = "Brand Updates Duplicate",
                    url = "/brands/updates-dup",
                ),
                hiddenComponent(uniqueId = "hidden_after", identifiersForAssignment = listOf("HIDDEN_B")),
            ),
        )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = testRetailerToken,
                requestId = any(),
                pageSize = any(),
                insightTypes = null,
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (
            listOf(
                BrandUpdateInformation(
                    productTiles = listOf(LeanProductTile(bestImage = brandUpdatesImage)),
                ),
            ) to null
            )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = testRetailerToken,
                requestId = any(),
                pageSize = any(),
                insightTypes = setOf(InsightType.NEW_TO_FAIRE_SOURCE),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } returns (
            listOf(
                BrandUpdateInformation(
                    productTiles = listOf(LeanProductTile(bestImage = faireSourceImage)),
                ),
            ) to null
            )
        every { retailerBrandInsightsFetcher.getUnseenUpdatesCount(testRetailerToken, any()) } returns 6L
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns isDiscoverySpeedEnabled

        val result = produceTopGrid(retailerCompilerContext()) as BrowseTabTopGridUpdatedData

        assertThat(result.tiles).containsExactly(
            BrowseTabTopGridTileData(
                identifier = "brand_updates",
                displayText = "Brand Updates",
                image = brandUpdatesImage,
                url = "/brands/updates",
                overlayText = "5+",
                settingsToAssignOnView = listOf("BU_SETTING", "HIDDEN_A"),
            ),
            BrowseTabTopGridTileData(
                identifier = "faire_source",
                displayText = "Faire Source",
                image = faireSourceImage,
                url = "/faire-source",
            ),
            BrowseTabTopGridTileData(
                identifier = "brand_updates",
                displayText = "Brand Updates Duplicate",
                image = brandUpdatesImage,
                url = "/brands/updates-dup",
                overlayText = "5+",
                settingsToAssignOnView = listOf("HIDDEN_B"),
            ),
        )
    }

    @Test
    fun `produces in discovery speed treatment renders only visible tiles when brand_updates and faire_source are hidden`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                hiddenComponent(uniqueId = "brand_updates"),
                hiddenComponent(uniqueId = "faire_source"),
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns true

        val result = produceTopGrid(retailerCompilerContext()) as BrowseTabTopGridUpdatedData

        assertThat(result.tiles.map { it.identifier }).containsExactly("bestsellers")
    }

    @Test
    fun `produces in discovery speed treatment drops the top grid when a rendered tile's insight failed upstream`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                visibleTextWithImage(uniqueId = "faire_source", text = "Faire Source", url = "/faire-source"),
            ),
        )
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns true
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = any(),
                requestId = any(),
                pageSize = any(),
                insightTypes = setOf(InsightType.NEW_TO_FAIRE_SOURCE),
                sortBy = any(),
                useSessionIgnoreCache = false,
            )
        } throws IllegalStateException("insights unavailable")

        assertThat(produceTopGrid(retailerCompilerContext())).isNull()
    }

    @Test
    fun `produces drops the top grid when its entries failed upstream`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } throws
            IllegalStateException("navigation unavailable")

        assertThat(produceTopGrid(retailerCompilerContext())).isNull()
    }

    @Test
    fun `produces returns tiles when the request is Android`() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
            ),
        )

        val result = produceTopGrid(retailerCompilerContext(isAndroidApp = true))

        assertThat(result).isNotNull()
    }

    @Test
    fun `convert emits a single grid component wrapping one visual nav tile per data tile`() {
        val image = Image(url = "https://cdn.test/img.png")
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = image,
                    url = "/category/Bestsellers",
                ),
                BrowseTabTopGridTileData(
                    identifier = "sale",
                    displayText = "Sale",
                    image = image,
                    url = "/category/Sale",
                ),
            ),
        )

        val components = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY)

        assertThat(components).hasSize(1)
        val grid = components.single().gridComponent
        assertThat(grid).isNotNull()
        assertThat(grid!!.tiles).hasSize(2)
        // Tiles are VisualNavTiles with the display text as title and the image URL as firstImageUrl.
        assertThat(grid.tiles.map { it.visualNavTile?.title })
            .containsExactly("Bestsellers", "Sale")
        assertThat(grid.tiles.map { it.visualNavTile?.firstImageUrl }).allMatch { it == image.url }
    }

    @Test
    fun `convert leaves visual nav tile subtitle empty when updateCount is null`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                ),
            ),
        )

        val components = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY)

        val tile = components.single().gridComponent!!.tiles.single().visualNavTile!!
        assertThat(tile.subtitle).isNull()
    }

    @Test
    fun `convert attaches each tile's settingsToAssignOnView to that tile's onView`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                ),
                BrowseTabTopGridTileData(
                    identifier = "sale",
                    displayText = "Sale",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Sale",
                    settingsToAssignOnView = listOf("TEST_SETTING_NAME", "OTHER_SETTING"),
                ),
            ),
        )

        val component = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY).single()

        val tileSettings = component.gridComponent!!.tiles.map { tile ->
            tile.onView.mapNotNull { it.assignSetting?.settingName }
        }
        assertThat(tileSettings).containsExactly(listOf(), listOf("TEST_SETTING_NAME", "OTHER_SETTING"))
        assertThat(component.onView).isEmpty()
    }

    @Test
    fun `convert does not assign settings from the expand-button onClick`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                    settingsToAssignOnView = listOf("TEST_SETTING_NAME"),
                ),
            ),
        )

        val component = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY).single()

        val expandOnClick = component.gridComponent!!.truncationBehaviour!!.expand!!.onClick
        assertThat(expandOnClick.mapNotNull { it.assignSetting }).isEmpty()
    }

    @Test
    fun `convert attaches click log event to the expand button`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                ),
            ),
        )

        val component = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY).single()
        val expand = component.gridComponent!!.truncationBehaviour!!.expand!!

        val onClickEventNames = expand.onClick.mapNotNull { it.logEvent?.eventName }
        assertThat(onClickEventNames)
            .containsExactly("categories-browse_tab_expand_top_grid_click-action_category_click")
    }

    @Test
    fun `convert applies grid container, spacing, and expand-button styling`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                ),
            ),
        )

        val component = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY).single()
        val grid = component.gridComponent!!

        // 8pt between tiles, 16pt outer horizontal padding, 8pt above the title, 24pt below the grid.
        assertThat(grid.style!!.rowSpacing).isEqualTo(Spacing.XS)
        assertThat(grid.style!!.columnSpacing).isEqualTo(Spacing.XS)
        assertThat(component.style!!.horizontalSpacing).isEqualTo(Spacing.R)
        assertThat(component.style!!.topSpacing).isEqualTo(Spacing.XS)
        assertThat(component.style!!.bottomSpacing).isEqualTo(Spacing.L)

        // The top grid for the Browse tab should not show an additional title.
        assertThat(grid.gridTitle).isNull()

        // Expand button is rendered as a Slate Secondary variant.
        assertThat(grid.truncationBehaviour!!.expand!!.variant).isEqualTo(ButtonElement.ButtonVariant.SECONDARY)

        // Every tile gets the peachy background hex on the VisualNavTile itself.
        assertThat(grid.tiles).allMatch {
            it.visualNavTile?.backgroundColor == ServerColor(colorHexValue = "#FDEBD0")
        }
    }

    @Test
    fun `convert sets notificationBadgeText from updateCount for brand_updates tile`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "brand_updates",
                    displayText = "Brand Updates",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/brands/updates",
                    overlayText = "10+",
                ),
            ),
        )

        val components = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY)

        val tile = components.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.notificationBadgeText).isEqualTo("10+")
    }

    @Test
    fun `convert leaves notificationBadgeText unset when updateCount is null`() {
        val data = BrowseTabTopGridUpdatedData(
            recommenderClassName = "BrowseTabTopGridProducerRecommender",
            identifier = "id",
            tiles = listOf(
                BrowseTabTopGridTileData(
                    identifier = "bestsellers",
                    displayText = "Bestsellers",
                    image = Image(url = "https://cdn.test/img.png"),
                    url = "/category/Bestsellers",
                ),
            ),
        )

        val components = recommender.convert(retailerCompilerContext(), data, TileBatch.EMPTY)

        val tile = components.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.notificationBadgeText).isNull()
    }

    private fun produceTopGrid(context: LayoutCompilerContext): RecommenderData? {
        val topGridEntries = runCatching { entriesProducer.produces(context) }
        return recommender.produces(
            context = context,
            topGridEntries = topGridEntries,
            brandUpdatesImage = runCatching { brandUpdatesImageProducer.produces(topGridEntries) },
            brandUpdatesBadge = runCatching { brandUpdatesBadgeProducer.produces(topGridEntries) },
            faireSourceImage = runCatching { faireSourceImageProducer.produces(topGridEntries) },
        )
    }

    private fun retailerCompilerContext(isAndroidApp: Boolean = false): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns testRetailerToken
        return compilerContext(session = session, isAndroidApp = isAndroidApp)
    }

    private fun compilerContext(
        session: SessionData,
        isAndroidApp: Boolean = false,
    ): UnimplementedLayoutCompilerContext {
        val request = mockk<RequestInformation>(relaxed = true)
        every { request.isAndroidApp } returns isAndroidApp
        every { request.isIosApp } returns !isAndroidApp
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val requestInformation: RequestInformation = request
            override val navigationTree: CategoryTree = mockk(relaxed = true)
        }
    }

    private fun visibleTextWithImage(
        uniqueId: String,
        text: String,
        url: String,
        image: Image = Image(url = "https://cdn.test/default.png"),
        identifiersForAssignment: List<String> = listOf(),
    ): NavigationCardComponent {
        return NavigationCardComponent(
            uniqueIdentifier = uniqueId,
            navigationComponent = NavigationComponent(
                uniqueIdentifier = uniqueId,
                visibility = NavigationVisibility.VISIBLE,
                identifiersForAssignment = identifiersForAssignment,
                textWithImageLink = NavigationTextWithImageLink(
                    image = image,
                    text = text,
                    url = url,
                ),
            ),
        )
    }

    private fun entryPointCard(
        faireSourceVisible: Boolean = true,
        faireSourceAssignment: List<String> = listOf(),
    ): NavigationCard {
        val faireSource = if (faireSourceVisible) {
            visibleTextWithImage(
                uniqueId = "faire_source",
                text = "Faire Source",
                url = "/faire-source",
                identifiersForAssignment = faireSourceAssignment,
            )
        } else {
            hiddenComponent(uniqueId = "faire_source", identifiersForAssignment = faireSourceAssignment)
        }
        return NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                visibleTextWithImage(uniqueId = "trending_products", text = "Trending", url = "/category/Trending"),
                visibleTextWithImage(uniqueId = "local", text = "Local", url = "/category/Local"),
                visibleTextWithImage(uniqueId = "new_brands", text = "New Brands", url = "/category/New Brands"),
                visibleTextWithImage(uniqueId = "new_products", text = "New Products", url = "/category/New Products"),
                visibleTextWithImage(uniqueId = "sale_hub", text = "Sale", url = "/category/Sale"),
                faireSource,
            ),
        )
    }

    private fun hiddenComponent(
        uniqueId: String,
        identifiersForAssignment: List<String> = listOf(),
    ): NavigationCardComponent {
        return NavigationCardComponent(
            uniqueIdentifier = uniqueId,
            navigationComponent = NavigationComponent(
                uniqueIdentifier = uniqueId,
                visibility = NavigationVisibility.HIDDEN,
                identifiersForAssignment = identifiersForAssignment,
            ),
        )
    }

    private fun stubCardWithHiddenValentinesTile() {
        every { navigationDataClassMapper.mapNavigationCardToProto(any(), any(), any()) } returns NavigationCard(
            components = listOf(
                visibleTextWithImage(uniqueId = "bestsellers", text = "Bestsellers", url = "/category/Bestsellers"),
                hiddenComponent(
                    uniqueId = CategoryPathIdentifiers.VALENTINES_DAY_SHOP,
                    identifiersForAssignment = listOf(VALENTINES_DAY_SHOP_VISIBILITY_261117.name),
                ),
                visibleTextWithImage(
                    uniqueId = "sale",
                    text = "Sale",
                    url = "/category/Sale",
                    identifiersForAssignment = listOf("SALE_SETTING"),
                ),
            ),
        )
    }

    private fun BrowseTabTopGridUpdatedData.settingsByTile(): Map<String, List<String>> =
        tiles.associate { it.identifier to it.settingsToAssignOnView }
}
