package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.category.navigation.NavigationTreeSetting.PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.VALENTINES_DAY_SHOP_VISIBILITY_261117
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactoryTestFixture.createUrlFactoryBuilderProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.browse_landing_page.BrowseTabTopGridBrandUpdatesBadgeResolver
import com.faire.layout.browse_landing_page.BrowseTabTopGridCardBuilder
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerRecommendationService.Payload
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerRecommendationService.Skeleton
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.navigation.NavigationDataClassMapper
import com.faire.navigation.ValentinesDayShopAssignmentRecorderFixtures
import com.faire.navigation.ValidatedNavigationCard
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.HomeCategoryPillsComponent
import com.faire.proto.data.HomeCategoryPillsComponent.Pill
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.NavigationCard
import com.faire.proto.data.NavigationCardComponent
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationTextWithImageLink
import com.faire.proto.data.NavigationVisibility
import com.faire.proto.data.ServerColor
import com.faire.proto.layout.LayoutRetailer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private const val REQUEST_ID = "request-id"
private const val MARKET_HEX = "#56160C"
private val MARKET_SERVER_COLOR = ServerColor(colorHexValue = MARKET_HEX)
private const val UNMAPPED_HEX = "#123456"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class HomepageCategoryPillsProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val browseTabTopGridCardBuilder = mockk<BrowseTabTopGridCardBuilder>()
    private val browseTabTopGridBrandUpdatesBadgeResolver = mockk<BrowseTabTopGridBrandUpdatesBadgeResolver>()
    private val navigationDataClassMapper = mockk<NavigationDataClassMapper>()
    private val navigationTree = mockk<CategoryTree>()
    private val stringTranslator = mockk<StringTranslator>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val valentinesDayShopAssignmentRecorder =
        ValentinesDayShopAssignmentRecorderFixtures.create(settings = settings)
    private val slateDesignTokenConverter = mockk<SlateDesignTokenConverter>()

    private val recommender = HomepageCategoryPillsProducerRecommender(
        settings = settings,
        browseTabTopGridCardBuilder = browseTabTopGridCardBuilder,
        navigationDataClassMapper = navigationDataClassMapper,
        browseTabTopGridBrandUpdatesBadgeResolver = browseTabTopGridBrandUpdatesBadgeResolver,
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = createUrlFactoryBuilderProvider(
            baseUrl = "https://www.faire.com".toHttpUrl(),
            settings = mockk(relaxed = true),
        ),
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        valentinesDayShopAssignmentRecorder = valentinesDayShopAssignmentRecorder,
        slateDesignTokenConverter = slateDesignTokenConverter,
    )

    private val topGridCard = ValidatedNavigationCard(uniqueIdentifier = "top_grid", subComponents = listOf())

    @BeforeEach
    fun setUp() {
        every { settings.get(any<RetailerSessionData>(), MOBILE_BROWSE_TAB_REMOVAL_261008) } returns true
        every { settings.get(RETAILER_TOKEN, PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER) } returns listOf()
        every { settings.getAndRecordAssignment(RETAILER_TOKEN, VALENTINES_DAY_SHOP_VISIBILITY_261117) } returns false
        every { browseTabTopGridCardBuilder.getBrowseTabTopGridCard() } returns topGridCard
        every { browseTabTopGridBrandUpdatesBadgeResolver.badgeText(RETAILER_TOKEN) } returns null
        every { stringTranslator.get(any<LocaleKey>(), "navigation.categories") } returns "Categories"
        every { sduiNavigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every { slateDesignTokenConverter.convertBackgroundServerColor(null) } returns null
        every { slateDesignTokenConverter.convertBackgroundServerColor(MARKET_HEX) } returns MARKET_SERVER_COLOR
        stubMappedCard()
    }

    @Test
    fun `drops the Valentine's on-view assignment and records nothing outside the peak window`() {
        stubCardWithHiddenValentinesEntry()

        assertThat(convertedOnViewSettings()).containsExactly("FAIRE_SOURCE_SETTING")
        verify(exactly = 0) {
            settings.getAndRecordAssignment(RETAILER_TOKEN, VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `records and keeps the Valentine's on-view assignment during the Valentine's peak window`() {
        every { settings.get(RETAILER_TOKEN, PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER) } returns
            listOf(CategoryPathIdentifiers.VALENTINES_DAY_SHOP)
        stubCardWithHiddenValentinesEntry()

        assertThat(convertedOnViewSettings()).containsExactly(
            VALENTINES_DAY_SHOP_VISIBILITY_261117.name,
            "FAIRE_SOURCE_SETTING",
        )
        verify(exactly = 1) {
            settings.getAndRecordAssignment(RETAILER_TOKEN, VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `does not record the Valentine's assignment outside the mobile apps`() {
        every { settings.get(RETAILER_TOKEN, PEAK_DEMAND_BROWSE_CATEGORY_PATH_IDENTIFIER) } returns
            listOf(CategoryPathIdentifiers.VALENTINES_DAY_SHOP)
        stubMappedCard(gridEntry(text = "Flash Sale", url = "/flash-sale"))

        recommender.produces(context(isMobileApp = false), marketHeroPayload = null)

        verify(exactly = 0) {
            settings.getAndRecordAssignment(RETAILER_TOKEN, VALENTINES_DAY_SHOP_VISIBILITY_261117)
        }
    }

    @Test
    fun `produces nothing outside the mobile apps`() {
        stubMappedCard(gridEntry(text = "Flash Sale", url = "/flash-sale"))

        assertThat(recommender.produces(context(isMobileApp = false), marketHeroPayload = null)).isNull()
    }

    @Test
    fun `produces nothing for retailers outside the Browse tab removal treatment`() {
        every { settings.get(any<RetailerSessionData>(), MOBILE_BROWSE_TAB_REMOVAL_261008) } returns false
        stubMappedCard(gridEntry(text = "Flash Sale", url = "/flash-sale"))

        assertThat(recommender.produces(context(), marketHeroPayload = null)).isNull()
    }

    @Test
    fun `puts the Categories pill first, with the grid icon and the browse url`() {
        stubMappedCard(gridEntry(text = "Flash Sale", url = "/flash-sale"))

        assertThat(producedPills().first()).isEqualTo(
            Pill(
                identifier = "categories",
                text = "Categories",
                icon = FaireIcon(type = FaireIcon.Type.GRID),
                onClick = listOf(Action(navigate = NavigateAction(link = "https://www.faire.com/browse"))),
                onView = viewLoggingActions("categories"),
            ),
        )
    }

    @Test
    fun `produces the Categories pill even when no top grid entry is renderable`() {
        stubMappedCard(gridEntry(text = "Local", url = "/category/Local", visibility = NavigationVisibility.HIDDEN))

        assertThat(producedPills().map { it.identifier }).containsExactly("categories")
    }

    @Test
    fun `follows Categories with every visible top grid entry in order, without icons`() {
        stubMappedCard(
            gridEntry(text = "Brand Updates", url = "/my-brands/updates"),
            gridEntry(text = "Bestsellers", url = "/category/Bestsellers"),
            gridEntry(text = "Faire Source", url = "/faire-source"),
        )

        assertThat(producedPills().drop(1)).containsExactly(
            Pill(
                identifier = "Brand Updates",
                text = "Brand Updates",
                onClick = listOf(Action(navigate = NavigateAction(link = "/my-brands/updates"))),
                onView = viewLoggingActions("Brand Updates"),
            ),
            Pill(
                identifier = "Bestsellers",
                text = "Bestsellers",
                onClick = listOf(Action(navigate = NavigateAction(link = "/category/Bestsellers"))),
                onView = viewLoggingActions("Bestsellers"),
            ),
            Pill(
                identifier = "Faire Source",
                text = "Faire Source",
                onClick = listOf(Action(navigate = NavigateAction(link = "/faire-source"))),
                onView = viewLoggingActions("Faire Source"),
            ),
        )
    }

    @Test
    fun `drops entries the top grid would not render`() {
        stubMappedCard(
            gridEntry(text = "Local", url = "/category/Local", visibility = NavigationVisibility.HIDDEN),
            gridEntry(text = "No Url", url = null),
            gridEntry(text = null, url = "/no-text"),
            gridEntry(text = "Flash Sale", url = "/flash-sale"),
        )

        assertThat(producedPills().drop(1).map { it.text }).containsExactly("Flash Sale")
    }

    @Test
    fun `badges the Brand Updates pill with the unseen updates text Browse shows`() {
        every { browseTabTopGridBrandUpdatesBadgeResolver.badgeText(RETAILER_TOKEN) } returns "10+"
        stubMappedCard(
            gridEntry(text = "Brand Updates", url = "/my-brands/updates", identifier = BRAND_UPDATES_IDENTIFIER),
        )

        assertThat(producedPills().last().notificationBadgeText).isEqualTo("10+")
    }

    @Test
    fun `leaves the Brand Updates pill unbadged when there are no unseen updates`() {
        stubMappedCard(
            gridEntry(text = "Brand Updates", url = "/my-brands/updates", identifier = BRAND_UPDATES_IDENTIFIER),
        )

        assertThat(producedPills().last().notificationBadgeText).isNull()
    }

    @Test
    fun `leaves pills other than Brand Updates unbadged`() {
        every { browseTabTopGridBrandUpdatesBadgeResolver.badgeText(RETAILER_TOKEN) } returns "10+"
        stubMappedCard(gridEntry(text = "Flash Sale", url = "/flash-sale"))

        assertThat(producedPills().map { it.notificationBadgeText }).containsExactly(null, null)
    }

    @Test
    fun `assigns every top grid entry's experiments on view, including entries hidden by them`() {
        stubMappedCard(
            gridEntry(text = "Local", url = "/category/Local", visibility = NavigationVisibility.HIDDEN)
                .withAssignments("LOCAL_HUB_SETTING"),
            gridEntry(text = "Faire Source", url = "/source")
                .withAssignments("FAIRE_SOURCE_SETTING", "LOCAL_HUB_SETTING"),
        )

        val data = recommender.produces(context(), marketHeroPayload = null) as HomepageCategoryPillsData
        val component = recommender.convert(context(), data, mockk<TileBatch>(relaxed = true)).single()

        assertThat(component.onView.map { it.assignSetting }).containsExactly(
            AssignSettingAction(settingName = "LOCAL_HUB_SETTING"),
            AssignSettingAction(settingName = "FAIRE_SOURCE_SETTING"),
        )
    }

    @Test
    fun `converts the pills into a single home category pills component`() {
        val pillData = HomepageCategoryPillData(
            identifier = "Sale",
            text = "Sale",
            url = "/category/Sale",
            icon = FaireIcon(type = FaireIcon.Type.GRID),
            badgeText = "10+",
        )

        val components = recommender.convert(
            context = context(),
            data = HomepageCategoryPillsData(pills = listOf(pillData)),
            batch = mockk<TileBatch>(relaxed = true),
        )

        with(components.single()) {
            assertThat(homeCategoryPillsComponent!!.pills).containsExactly(
                Pill(
                    identifier = "Sale",
                    text = "Sale",
                    icon = FaireIcon(type = FaireIcon.Type.GRID),
                    onClick = listOf(Action(navigate = NavigateAction(link = "/category/Sale"))),
                    notificationBadgeText = "10+",
                    onView = viewLoggingActions("Sale"),
                ),
            )
            assertThat(loggingData!!.componentName).isEqualTo(SDUIHomeCategoryPillsComponentFactory.COMPONENT_NAME)
        }
    }

    @Test
    fun `paints the market hero's background behind the pills on the market home`() {
        val component = producedComponent(
            context = context(displayPage = DisplayPage.FAIRE_MARKET_HOMEPAGE_V2),
            marketHeroPayload = marketHeroPayload(backgroundColor = MARKET_HEX),
        )

        assertThat(component.style!!.backgroundServerColor).isEqualTo(MARKET_SERVER_COLOR)
        assertThat(component.homeCategoryPillsComponent!!.variant)
            .isEqualTo(HomeCategoryPillsComponent.Variant.MARKET)
    }

    @Test
    fun `keeps the default pills on the market home when there is no market hero`() {
        val component = producedComponent(
            context = context(displayPage = DisplayPage.FAIRE_MARKET_HOMEPAGE_V2),
            marketHeroPayload = null,
        )

        assertThat(component.style!!.backgroundServerColor).isNull()
        assertThat(component.homeCategoryPillsComponent!!.variant).isNull()
    }

    @Test
    fun `keeps the default pills on the market home when the market hero has no background color`() {
        val component = producedComponent(
            context = context(displayPage = DisplayPage.FAIRE_MARKET_HOMEPAGE_V2),
            marketHeroPayload = marketHeroPayload(backgroundColor = null),
        )

        assertThat(component.style!!.backgroundServerColor).isNull()
        assertThat(component.homeCategoryPillsComponent!!.variant).isNull()
    }

    @Test
    fun `keeps the default pills on the market home when the market hero's color has no Slate token`() {
        every { slateDesignTokenConverter.convertBackgroundServerColor(UNMAPPED_HEX) } returns null

        val component = producedComponent(
            context = context(displayPage = DisplayPage.FAIRE_MARKET_HOMEPAGE_V2),
            marketHeroPayload = marketHeroPayload(backgroundColor = UNMAPPED_HEX),
        )

        assertThat(component.style!!.backgroundServerColor).isNull()
        assertThat(component.homeCategoryPillsComponent!!.variant).isNull()
    }

    @Test
    fun `keeps the default pills on the regular home, even during a market`() {
        val component = producedComponent(
            context = context(displayPage = DisplayPage.HOMEPAGE),
            marketHeroPayload = marketHeroPayload(backgroundColor = MARKET_HEX),
        )

        assertThat(component.homeCategoryPillsComponent!!.variant).isNull()
    }

    private fun producedComponent(context: LayoutCompilerContext, marketHeroPayload: Payload?): Component {
        val data = recommender.produces(context, marketHeroPayload = marketHeroPayload) as HomepageCategoryPillsData
        return recommender.convert(context, data, mockk<TileBatch>(relaxed = true)).single()
    }

    private fun marketHeroPayload(backgroundColor: String?): Payload = Payload(
        skeleton = Skeleton(
            retailerIdentifier = RETAILER_TOKEN.id,
            primaryMarketLogoImage = null,
            backgroundMarketIconImage = null,
            mainTextColor = null,
            descriptionTextColor = null,
            backgroundColor = backgroundColor,
        ),
        descriptionText = null,
        promotionalEventName = "Faire Market",
    )

    private fun producedPills(): List<Pill> {
        val context = context()
        val data = recommender.produces(context, marketHeroPayload = null) as HomepageCategoryPillsData
        return recommender.convert(context, data, mockk<TileBatch>(relaxed = true))
            .single().homeCategoryPillsComponent!!.pills
    }

    private fun context(
        isMobileApp: Boolean = true,
        displayPage: DisplayPage = DisplayPage.HOMEPAGE,
    ): LayoutCompilerContext =
        CategoryPillsTestLayoutCompilerContext(
            navigationTree = navigationTree,
            requestInformation = mockk { every { this@mockk.isMobileApp } returns isMobileApp },
        ).setRequestId(REQUEST_ID).setDisplayPage(displayPage)

    private fun viewLoggingActions(pillIdentifier: String): List<Action> = listOf(
        Action(
            logEvent = LoggingAction(
                eventName = SDUIHomeCategoryPillsComponentFactory.PILL_VIEW_EVENT_NAME,
                parameters = listOf(pillIdentifier, REQUEST_ID),
            ),
        ),
    )

    private fun stubMappedCard(vararg components: NavigationCardComponent) {
        every {
            navigationDataClassMapper.mapNavigationCardToProto(
                validatedNavigationCard = topGridCard,
                retailerToken = RETAILER_TOKEN,
                navigationTree = navigationTree,
            )
        } returns NavigationCard(components = components.toList())
    }

    private fun stubCardWithHiddenValentinesEntry() {
        stubMappedCard(
            gridEntry(
                text = "Valentine's Day Shop",
                url = "/category/valentines",
                visibility = NavigationVisibility.HIDDEN,
            ).withAssignments(VALENTINES_DAY_SHOP_VISIBILITY_261117.name),
            gridEntry(text = "Faire Source", url = "/source").withAssignments("FAIRE_SOURCE_SETTING"),
        )
    }

    private fun convertedOnViewSettings(): List<String?> {
        val data = recommender.produces(context(), marketHeroPayload = null) as HomepageCategoryPillsData
        val component = recommender.convert(context(), data, mockk<TileBatch>(relaxed = true)).single()
        return component.onView.map { it.assignSetting?.settingName }
    }

    private fun gridEntry(
        text: String?,
        url: String?,
        visibility: NavigationVisibility = NavigationVisibility.VISIBLE,
        identifier: String? = text,
    ): NavigationCardComponent = NavigationCardComponent(
        navigationComponent = NavigationComponent(
            uniqueIdentifier = identifier,
            visibility = visibility,
            textWithImageLink = NavigationTextWithImageLink(text = text, url = url),
        ),
    )
}

private fun NavigationCardComponent.withAssignments(vararg settingNames: String): NavigationCardComponent =
    copy(navigationComponent = navigationComponent!!.copy(identifiersForAssignment = settingNames.toList()))

private class CategoryPillsTestLayoutCompilerContext(
    override val navigationTree: CategoryTree,
    override val requestInformation: RequestInformation,
) : LayoutCompilerContext() {
    override val retailer: LayoutRetailer? = null
    override val retailerTokenOptional: Token<RETAILER> = RETAILER_TOKEN
    override val categoryTree: CategoryTree = mockk(relaxed = true)
    override val sessionData: SessionData = mockk<RetailerSessionData>(relaxed = true)
    override val isApparelRetailer: Boolean = false
    override val localeKey: LocaleKey = LocaleKey.ENGLISH
    override val zipCodeProtectedBrands: Set<Token<BRAND>> = setOf()
    override val brandExclusionRules: Set<BrandExclusionRule> = setOf()
    override val layoutCompilerName: String = "test-layout-compiler"
    override val badgeRenderingConfig: LegacyRenderingConfig = mockk(relaxed = true)
    override val userEmailAddress: String? = null
    override val isMultiUserRetailer: Boolean = false

    override fun getLayoutCalculator(): LayoutCalculator = mockk(relaxed = true)
}
