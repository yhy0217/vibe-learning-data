package com.faire.layout.homepage

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselVariant
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveFloat
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.seo.support.CoreSeoSettings.ENGLISH_PROFANITY_AND_ILLEGAL_DISCOVER_TERMS_LIST
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageShortcutsRecommenderSearchesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var homepageShortcutsRecommenderTestUtils: HomepageShortcutsRecommenderTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var frequentRecentSearchesDynamoBackedDataProvider: FrequentRecentSearchesDynamoBackedDataProvider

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
    fun `can generate search carousel tiles`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        val frequentAndRecent = listOf(
            "missspelt",
            " with extra spaces ",
            "   ",
        )
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to frequentAndRecent),
        )

        searchServiceClient.overrideCustomSpellCheckSearches("missspelt", "misspelt")

        val misspeltProducts = homepageShortcutsRecommenderTestUtils.setUpQuery("misspelt", 2)
        val withExtraSpacesProducts = homepageShortcutsRecommenderTestUtils.setUpQuery("with extra spaces", 2)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        with(retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertThat(loggingData!!.componentType).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL.name)
            assertThat(carouselComponent!!.title!!.text).isEqualTo("Welcome to Faire, Test")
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
            val tiles = carouselComponent!!.tiles
            assertThat(carouselComponent!!.tiles).hasSize(8)
            val expectedPrimaryTextList = listOf(
                // search queries
                "Misspelt",
                "With extra spaces",
                // rest of categories (from layout service's category tree fixture)
                "Bedding",
                "Bath",
                "Garden & Outdoor",
                "Cats",
                "Dogs",
                "Beverages",
            )
            assertThat(tiles.map { it.visualNavTile!!.title })
                .containsExactlyElementsOf(expectedPrimaryTextList)

            tiles[0].assertSearchTile(
                typeOfSearch = "SEARCH",
                index = 1,
                query = "Misspelt",
                url = "/search?q=misspelt",
                products = misspeltProducts,
                instanceIdentifier = "misspelt",
            )
            tiles[1].assertSearchTile(
                typeOfSearch = "SEARCH",
                index = 2,
                query = "With extra spaces",
                url = "/search?q=with%20extra%20spaces",
                products = withExtraSpacesProducts,
                instanceIdentifier = "with_extra_spaces",
            )
        }
    }

    @Test
    fun `shows top 2 frequent recent searches as shortcuts`() {
        val frequentAndRecent = listOf("espresso", "chocolate bars", "bananas", "chips")
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to frequentAndRecent),
        )

        homepageShortcutsRecommenderTestUtils.setUpQuery("espresso", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("chocolate bars", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("bananas", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("chips", 2)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val tiles = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val searchTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/search") }
        val primaryTextList = listOf("Espresso", "Chocolate bars")

        assertThat(searchTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(primaryTextList)
    }

    @Test
    fun `filters out similar queries by edit distance in search shortcuts`() {
        val frequentAndRecent = listOf("espresso", "nespresso", "espresso machine")
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to frequentAndRecent),
        )

        homepageShortcutsRecommenderTestUtils.setUpQuery("espresso", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("espresso machine", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("nespresso", 2)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val tiles = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val searchTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/search") }
        val primaryTextList = listOf("Espresso", "Espresso machine")

        assertThat(searchTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(primaryTextList)
    }

    @Test
    fun `omits searches containing profanity from search shortcuts`() {
        settingsMutator.writeSingleValue(ENGLISH_PROFANITY_AND_ILLEGAL_DISCOVER_TERMS_LIST, listOf("anal"))
        val frequentAndRecent = listOf("anal photography", "analog photography")
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to frequentAndRecent),
        )

        homepageShortcutsRecommenderTestUtils.setUpQuery("anal photography", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("analog photography", 2)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val tiles = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val searchTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/search") }

        assertThat(searchTiles.map { it.visualNavTile!!.title })
            .containsExactly("Analog photography")
    }

    @Test
    fun `skips searches that spell-correct to profanity without using a shortcut slot`() {
        settingsMutator.writeSingleValue(ENGLISH_PROFANITY_AND_ILLEGAL_DISCOVER_TERMS_LIST, listOf("anal"))
        val frequentAndRecent = listOf("anl photography", "analog photography", "espresso")
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to frequentAndRecent),
        )

        searchServiceClient.overrideCustomSpellCheckSearches("anl photography", "anal photography")
        homepageShortcutsRecommenderTestUtils.setUpQuery("anal photography", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("analog photography", 2)
        homepageShortcutsRecommenderTestUtils.setUpQuery("espresso", 2)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val tiles = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val searchTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/search") }

        assertThat(searchTiles.map { it.visualNavTile!!.title })
            .containsExactly("Analog photography", "Espresso")
    }
}
