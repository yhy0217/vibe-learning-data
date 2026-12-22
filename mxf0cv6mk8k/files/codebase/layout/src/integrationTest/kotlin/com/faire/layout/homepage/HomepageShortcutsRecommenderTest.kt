package com.faire.layout.homepage

import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.category.CategoryUrlIds
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_261028
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory.Companion.FILTERS_INSIDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselVariant
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.ImageOrIcon
import com.faire.proto.data.Membership
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.languages.Language
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_START_DATE
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.SettingsMutator
import com.faire.users.AccountUserStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val INSIDER_SHORTCUT_IMAGE_COUNT = 2
private const val INSIDER_HUB_FALLBACK_FRONT_IMAGE_URL =
    "https://cdn.faire.com/fastly/9eec3b6f332521b674762cca9f4b8e3a893fead1147cb80b5f62c5f6aa318fb5.png"
private const val INSIDER_HUB_FALLBACK_BACK_IMAGE_URL =
    "https://cdn.faire.com/fastly/bbf57e79188647e8a322038012e1e4ed5706afa3314750f1c4c5e4f49f2c3894.png"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageShortcutsRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var homepageShortcutsRecommenderTestUtils: HomepageShortcutsRecommenderTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerToken = retailerUser.token,
            firstName = "Test",
        )
    }

    @Test
    fun `displays appropriate text for multiuser accounts`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        val multiUserRetailer = retailerUserTesterFactory.create()
        val retailerName = multiUserRetailer.getRetailer().name

        // Create owner + sub-user account users (retailerHasActiveSubUsers requires rowCount > 1)
        testSetupHelper.createAccountUser(
            userToken = multiUserRetailer.getBasicUser().token!!.toToken(),
            brandToken = Token.generate(),
            retailerToken = multiUserRetailer.token,
            status = AccountUserStatus.ACTIVE,
        )
        testSetupHelper.createAccountUser(
            userToken = Token.generate(),
            brandToken = Token.generate(),
            retailerToken = multiUserRetailer.token,
            status = AccountUserStatus.ACTIVE,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title!!.text,
        ).isEqualTo("Welcome to Faire, Test")

        testSetupHelper.refreshHomepageForRetailer(multiUserRetailer.token)
        assertThat(
            multiUserRetailer.getHomepageSDUIViewLayout()
                .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title!!.text,
        ).isEqualTo("Welcome back, $retailerName")

        clock.advance(2, TimeUnit.DAYS)
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title!!.text,
        ).isEqualTo("Welcome back, Test")

        testSetupHelper.refreshHomepageForRetailer(multiUserRetailer.token)
        assertThat(
            multiUserRetailer.getHomepageSDUIViewLayout()
                .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title!!.text,
        ).isEqualTo("Welcome back, $retailerName")
    }

    @Test
    fun `does not display text for multiuser accounts when REMOVE_HP_WELCOME_MESSAGE_260309 is on`() {
        val multiUserRetailer = retailerUserTesterFactory.create()

        // Create owner + sub-user account users (retailerHasActiveSubUsers requires rowCount > 1)
        testSetupHelper.createAccountUser(
            userToken = multiUserRetailer.getBasicUser().token!!.toToken(),
            brandToken = Token.generate(),
            retailerToken = multiUserRetailer.token,
            status = AccountUserStatus.ACTIVE,
        )
        testSetupHelper.createAccountUser(
            userToken = Token.generate(),
            brandToken = Token.generate(),
            retailerToken = multiUserRetailer.token,
            status = AccountUserStatus.ACTIVE,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title,
        ).isNull()

        testSetupHelper.refreshHomepageForRetailer(multiUserRetailer.token)
        assertThat(
            multiUserRetailer.getHomepageSDUIViewLayout()
                .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title,
        ).isNull()

        clock.advance(2, TimeUnit.DAYS)
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title,
        ).isNull()

        testSetupHelper.refreshHomepageForRetailer(multiUserRetailer.token)
        assertThat(
            multiUserRetailer.getHomepageSDUIViewLayout()
                .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title,
        ).isNull()
    }

    @Test
    fun `does not display text for single user accounts when REMOVE_HP_WELCOME_MESSAGE_260309 is on`() {
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        with(retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertThat(carouselComponent!!.title).isNull()
        }
    }

    @Test
    fun `when homepage web is shown and RESPONSIVE_MOBILE_TILE_WIDTH_260306 is enabled, correct responsiveTiles is provided`() {
        settingsMutator.writeSingleValue(RESPONSIVE_MOBILE_TILE_WIDTH_260306, true)
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        with(retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertThat(carouselComponent!!.variant).isEqualTo(CarouselVariant.CAROUSEL_VARIANT_DYNAMIC_TWO_ROW)
            assertThat(carouselComponent!!.style!!.tileWidth).isEqualTo(
                CarouselStyle.TileWidth(
                    FractionalTileWidth(
                        ResponsiveFloat(
                            mobileAndAbove = 2.25f,
                            tabletAndAbove = 3f,
                            desktopAndAbove = 4f,
                            xLargeAndAbove = 4f,
                            xxLargeAndAbove = 5f,
                        ),
                    ),
                ),
            )
            assertThat(style!!.responsiveTopSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                ),
            )
            assertThat(style!!.responsiveBottomSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                ),
            )
            assertThat(onView).containsExactlyInAnyOrder(
                Action(assignSetting = AssignSettingAction(RESPONSIVE_MOBILE_TILE_WIDTH_260306.name)),
                Action(assignSetting = AssignSettingAction(CUSTOM_HUB_261028.name)),
            )
        }
    }

    @Test
    fun `when homepage web is shown and RESPONSIVE_MOBILE_TILE_WIDTH_260306 is disabled, correct responsiveTiles is provided`() {
        settingsMutator.writeSingleValue(RESPONSIVE_MOBILE_TILE_WIDTH_260306, false)
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        with(retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertThat(carouselComponent!!.style!!.tileWidth).isEqualTo(
                CarouselStyle.TileWidth(
                    FractionalTileWidth(
                        ResponsiveFloat(
                            mobileAndAbove = 2f,
                            tabletAndAbove = 3f,
                            desktopAndAbove = 4f,
                            xLargeAndAbove = 4f,
                            xxLargeAndAbove = 5f,
                        ),
                    ),
                ),
            )
            assertThat(onView).containsExactlyInAnyOrder(
                Action(assignSetting = AssignSettingAction(RESPONSIVE_MOBILE_TILE_WIDTH_260306.name)),
                Action(assignSetting = AssignSettingAction(CUSTOM_HUB_261028.name)),
            )
        }
    }

    @Test
    fun `when homepage web is shown, correct responsive horizontal spacing is provided`() {
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        with(retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertThat(carouselComponent!!.variant).isEqualTo(CarouselVariant.CAROUSEL_VARIANT_DYNAMIC_TWO_ROW)
            assertThat(this.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        }
    }

    @Test
    fun `localization testing for homepage shortcuts in different languages`() {
        // Create French retailer to test localization
        val frenchRetailer = retailerUserTesterFactory.create(language = Language.FRA)

        val (brand1, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "French Brand",
            retailer = frenchRetailer,
            numOfProducts = 1,
        )
        val (brand2, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "French Brand II",
            retailer = frenchRetailer,
            numOfProducts = 1,
        )

        homepageShortcutsRecommenderTestUtils.setupBrandTestEmbeddings(listOf(brand1, brand2))

        testSetupHelper.refreshHomepageForRetailer(frenchRetailer.token)
        val frenchHomepageShortcuts = frenchRetailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        assertThat(frenchHomepageShortcuts).hasSize(8)
        with(frenchHomepageShortcuts[1].visualNavTile!!) {
            assertThat(subtitle).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "layout.homepage_shortcuts.brand_insights.subtitle"),
            )
            assertThat(title).isEqualTo("French Brand")
        }

        with(frenchHomepageShortcuts.last().visualNavTile!!) {
            assertThat(subtitle).isNull()
            assertThat(title).isEqualTo("fr_FR:Beverages")
        }
    }

    @Test
    fun `hides shortcuts on the mobile app`() {
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val shortcutsComponent = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)
        }

        assertThat(shortcutsComponent).isNull()
    }

    @Test
    fun `shows shortcuts on web`() {
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val shortcutsComponent = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)

        assertThat(shortcutsComponent).isNotNull()
        assertThat(shortcutsComponent!!.carouselComponent!!.tiles).isNotEmpty()
    }

    @Test
    fun `INSIDER_NUX_XP treatment + TRIAL on web shows insider trial welcome with INSIDER_KEY prefix icon`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInInsiderTrial(retailerUser.token)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val title = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.title!!

        assertThat(title.text).isEqualTo("Hi, Test! You’re now an Insider")
        assertThat(title.prefixElement).isEqualTo(
            ImageOrIcon(
                icon = FaireIcon(
                    type = FaireIcon.Type.INSIDER_KEY,
                    iconSize = Sizing.SIZING_S,
                    colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                ),
                imageOrIconSize = Sizing.SIZING_S,
            ),
        )
    }

    @Test
    fun `INSIDER_NUX_XP treatment + TRIAL on web prepends Insider Hub shortcut tile with label and subtitle`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInInsiderTrial(retailerUser.token)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(INSIDER_SHORTCUT_IMAGE_COUNT) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = INSIDER_FREE_SHIPPING,
            results = products.map { it.token },
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val firstShortcutTile = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.tiles.first()
        val firstTile = firstShortcutTile.visualNavTile!!

        assertThat(firstTile.title).isEqualTo("Insider free shipping")
        assertThat(firstTile.subtitle)
            .isEqualTo(stringTranslator.get("layout.homepage.shortcut.insider.subtitle"))
        assertThat(firstTile.firstImageUrl).isNotNull()
        assertThat(firstTile.secondImageUrl).isNotNull()
        assertThat(firstShortcutTile.onClick.first().navigate!!.link)
            .isEqualTo("/category/${CategoryUrlIds.C1_BESTSELLERS}?$FILTERS_INSIDER")
    }

    @Test
    fun `INSIDER_NUX_XP treatment + TRIAL on web uses fallback images when Insider Hub products are unavailable`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInInsiderTrial(retailerUser.token)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val firstTile = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.tiles.first().visualNavTile!!

        assertThat(firstTile.title).isEqualTo("Insider free shipping")
        assertThat(listOfNotNull(firstTile.firstImageUrl, firstTile.secondImageUrl)).containsExactly(
            INSIDER_HUB_FALLBACK_FRONT_IMAGE_URL,
            INSIDER_HUB_FALLBACK_BACK_IMAGE_URL,
        )
    }

    @Test
    fun `INSIDER_NUX_XP treatment + TRIAL on web renders Insider Hub VisualNavTile with Insider surface color`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInInsiderTrial(retailerUser.token)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val tiles = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!.tiles

        val insiderTile = tiles.first().visualNavTile!!
        assertThat(insiderTile.title).isEqualTo("Insider free shipping")
        assertThat(insiderTile.backgroundColor!!.colorHexValue).isEqualTo("#F2F5F5")
        assertThat(tiles[1].visualNavTile!!.backgroundColor).isNull()
    }

    @Test
    fun `INSIDER_NUX_XP control does not show insider welcome, prefix icon, or Insider Hub tile`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, false)
        putRetailerInInsiderTrial(retailerUser.token)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val shortcuts = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!

        assertThat(shortcuts.title!!.text).isEqualTo("Welcome to Faire, Test")
        assertThat(shortcuts.title!!.prefixElement).isNull()
        assertThat(shortcuts.tiles.first().visualNavTile!!.title)
            .isNotEqualTo("Insider free shipping")
    }

    @Test
    fun `INSIDER_NUX_XP treatment + TRIAL but enrolled before launch shows no insider welcome, prefix icon, or Insider Hub tile`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInInsiderTrial(retailerUser.token)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_START_DATE, clock.currentDateTime().plusDays(1).millis)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val shortcuts = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!

        assertThat(shortcuts.title!!.text).isEqualTo("Welcome to Faire, Test")
        assertThat(shortcuts.title!!.prefixElement).isNull()
        assertThat(shortcuts.tiles.first().visualNavTile!!.title)
            .isNotEqualTo("Insider free shipping")
    }

    @Test
    fun `INSIDER_NUX_XP treatment + EVERGREEN (ACTIVE) on web shows retailer-name welcome with insider icon, no Insider Hub tile`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)
        putRetailerInMembershipState(retailerUser.token, Membership.State.ACTIVE)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val shortcuts = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!.carouselComponent!!
        val retailerName = retailerUser.getRetailer().name

        assertThat(shortcuts.title!!.text).isEqualTo("Welcome back, $retailerName")
        assertThat(shortcuts.title!!.prefixElement).isEqualTo(
            ImageOrIcon(
                icon = FaireIcon(
                    type = FaireIcon.Type.INSIDER_KEY,
                    iconSize = Sizing.SIZING_S,
                    colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                ),
                imageOrIconSize = Sizing.SIZING_S,
            ),
        )
        assertThat(shortcuts.tiles.first().visualNavTile!!.title)
            .isNotEqualTo("Insider free shipping")
    }

    private fun putRetailerInInsiderTrial(retailerToken: Token<RETAILER>) =
        putRetailerInMembershipState(retailerToken, Membership.State.TRIALING)

    private fun putRetailerInMembershipState(retailerToken: Token<RETAILER>, state: Membership.State) {
        testSetupHelper.createMembership(retailerToken = retailerToken, state = state)
        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(
                latestMembership = Membership(
                    state = state,
                    active = true,
                    createdAt = clock.currentTimeMillis(),
                ),
            )
        }
    }
}
