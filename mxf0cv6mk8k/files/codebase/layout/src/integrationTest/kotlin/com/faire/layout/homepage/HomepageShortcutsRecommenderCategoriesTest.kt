package com.faire.layout.homepage

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryUrlIds
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_261028
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.images.selectPrimaryImage
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.category.RecordCategoryNodesVisibilityRequest.Source.HOMEPAGE_COMPONENT
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselVariant
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.PreSignUpActivity
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.languages.Language
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesDynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesV2DynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivityProviderKey
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CUSTOM_PRODUCTS_UNAVAILABLE_LOG = "Custom products are unavailable for homepage shortcuts"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageShortcutsRecommenderCategoriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var categoriesForYouRecommenderTestHelper: CategoriesForYouRecommenderTestHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var preSignUpActivitiesDynamoBackedDataProvider: PreSignUpActivitiesDynamoBackedDataProvider

    @Inject
    private lateinit var preSignUpActivitiesV2DynamoBackedDataProvider: PreSignUpActivitiesV2DynamoBackedDataProvider

    private lateinit var retailer: RetailerUserTester
    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.navigationTreeNodes)

        retailer = retailerUserTesterFactory.create(
            country = Country.USA,
            state = LegacyStateOrProvince.CA,
        )
        testSetupHelper.createUser(
            userToken = retailer.getBasicUser().token!!.toToken(),
            retailerToken = retailer.token,
            firstName = "Test",
        )
        addLocalProductsToNavigationTree()
        // Add images for all categories used in fallback behavior to prevent NPEs
        addImagesForCategoryNodes(
            listOf(
                "home_living|bedding",
                "home_living|bath",
                "home_living|garden_outdoor",
                "pets|cats",
                "pets|dogs",
                "food_drink|beverages",
                "women|apparel",
                "jewelry|bracelets",
            ),
        )
    }

    @Test
    fun `can generate category carousel tiles`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        addImagesForCategoryNodes(
            listOf(
                "home_living|bedding",
                "home_living|bath",
                "home_living|garden_outdoor",
                "pets|cats",
                "pets|dogs",
                "food_drink|beverages",
                "women|apparel",
            ),
        )
        setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        with(retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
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
            val expectedListOfTileText = listOf(
                "Local",
                "Bedding",
                "Bath",
                "Garden & Outdoor",
                "Cats",
                "Dogs",
                "Beverages",
                "Apparel",
            )
            assertThat(carouselComponent!!.tiles).hasSize(8)
            assertThat(tiles.map { it.visualNavTile!!.title })
                .containsExactlyElementsOf(expectedListOfTileText)
            val expectedCategoryKeys = listOf(
                CategoryPathIdentifiers.LOCAL_PRODUCTS,
                "home_living|bedding",
                "home_living|bath",
                "home_living|garden_outdoor",
                "pets|cats",
                "pets|dogs",
                "food_drink|beverages",
                "women|apparel",
            )

            assertThat(
                tiles.map {
                    it.onView[0].recordCategoryNodesVisibility!!.categoryPathIdentifiers.single()
                },
            ).containsExactlyElementsOf(
                expectedCategoryKeys,
            )
            for (index in 0 until tiles.size) {
                val tile = tiles[index]
                assertThat(tile.loggingData!!.instanceIdentifier).isNotNull()
                // Normal categories do not have subtitle text
                if (index > 0) {
                    assertThat(tile.visualNavTile!!.subtitle).isNull()
                    tile.assertOnClickAndOnView("CATEGORY", index + 1, expectedCategoryKeys[index], "/category")
                    assertThat(tile.visualNavTile!!.firstImageUrl).isNotNull()
                    assertThat(tile.visualNavTile!!.secondImageUrl).isNotNull()
                } else {
                    assertThat(tile.visualNavTile!!.subtitle).isEqualTo("California brands")
                    tile.assertOnClickAndOnView("CATEGORY", 1, expectedCategoryKeys[index], "/category")
                }

                assertThat(tile.onView[0].recordCategoryNodesVisibility!!.source).isEqualTo(HOMEPAGE_COMPONENT)
            }
        }
    }

    @Test
    fun `defaults to local country for non nam`() {
        val frenchRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            language = Language.FRA,
            state = null,
        )

        val products = setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)

        testSetupHelper.refreshHomepageForRetailer(frenchRetailer.token)
        val homepageShortcutsTiles = frenchRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        val localCategory = homepageShortcutsTiles.first()
        localCategory.assertOnClickAndOnView(
            "CATEGORY",
            1,
            CategoryPathIdentifiers.LOCAL_PRODUCTS,
            "/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}",
        )
        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "categories.local"),
            )
            assertThat(visualNavTile!!.subtitle).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "layout.homepage_shortcuts.based_in_country_brands.france"),
            )
            assertThat(visualNavTile!!.firstImageUrl).isNotNull()
            assertThat(visualNavTile!!.secondImageUrl).isNotNull()
            val expectedProductImages = products.take(2).map { it.images.selectPrimaryImage()!!.url }
            assertThat(listOfNotNull(visualNavTile!!.firstImageUrl, visualNavTile!!.secondImageUrl))
                .containsExactlyElementsOf(expectedProductImages)
        }
    }

    @Test
    fun `defaults to province or state for nam`() {
        val canadaRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            state = LegacyStateOrProvince.ON,
        )
        val products = setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)

        testSetupHelper.refreshHomepageForRetailer(canadaRetailer.token)
        val homepageShortcutsTiles = canadaRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        val localCategory = homepageShortcutsTiles.first()
        localCategory.assertOnClickAndOnView(
            "CATEGORY",
            1,
            CategoryPathIdentifiers.LOCAL_PRODUCTS,
            "/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}",
        )
        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo("Local")
            assertThat(visualNavTile!!.subtitle).isEqualTo("Ontario brands")

            val expectedProductImages = products.take(2).map { it.images.selectPrimaryImage()!!.url }
            assertThat(listOfNotNull(visualNavTile!!.firstImageUrl, visualNavTile!!.secondImageUrl))
                .containsExactlyElementsOf(expectedProductImages)
        }
    }

    @Test
    fun `if no address local shortcut is not generated`() {
        val noAddressRetailer = retailerUserTesterFactory.create()
        testSetupHelper.refreshHomepageForRetailer(noAddressRetailer.token)
        val homepageShortcutsTiles = noAddressRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        assertThat(homepageShortcutsTiles.map { it.visualNavTile!!.title })
            .containsExactly(
                "Bedding",
                "Bath",
                "Garden & Outdoor",
                "Cats",
                "Dogs",
                "Beverages",
                "Apparel",
                "Bracelets",
            )
    }

    @Test
    fun `recent activity-based categories are prioritized in homepage shortcuts`() {
        categoriesForYouRecommenderTestHelper.assignCategoriesAndEngageProducts(retailer)

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val homepageShortcutsTiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val expectedListOfTileText = listOf(
            "Warm",
            "Hot",
            "Cool",
            "Bedding",
            "Bath",
            "Garden & Outdoor",
            "Cats",
            "Dogs",
        )
        assertThat(homepageShortcutsTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(expectedListOfTileText)
    }

    @Test
    fun `pre-signup category logic influences homepage shortcuts`() {
        val preSignupBrand = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(
            brandToken = preSignupBrand.token,
            taxonomyType = "Coffee Beans",
        )

        // Create a new retailer with pre-signup activities
        val retailerWithPreSignup = retailerUserTesterFactory.create()

        val preSignUpActivities = listOf(
            PreSignUpActivity(
                type = PreSignUpActivity.PreSignUpActivityType.LANDING,
                brandToken = preSignupBrand.token.id,
            ),
            PreSignUpActivity(
                type = PreSignUpActivity.PreSignUpActivityType.SIGNUP,
                categoryPathIdentifier = "food_drink|beverages|coffee",
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = preSignUpActivitiesDynamoBackedDataProvider,
            keyToValue = preSignUpActivities.associateBy { activity ->
                PreSignUpActivityProviderKey(retailerWithPreSignup.token, activity.type!!)
            },
        )
        val activitiesV2 = preSignUpActivities + PreSignUpActivity(
            type = PreSignUpActivity.PreSignUpActivityType.BROWSING,
            brandToken = preSignupBrand.token.id,
        )
        dataProviderTester.insertIntoDynamo(preSignUpActivitiesV2DynamoBackedDataProvider, mapOf(retailerWithPreSignup.token to activitiesV2), reset = false)

        testSetupHelper.refreshHomepageForRetailer(retailerWithPreSignup.token)
        val homepageShortcutsTiles = retailerWithPreSignup.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val expectedListOfTileText = listOf(
            "Coffee",
            "Bedding",
            "Bath",
            "Garden & Outdoor",
            "Cats",
            "Dogs",
            "Beverages",
            "Apparel",
        )
        assertThat(homepageShortcutsTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(expectedListOfTileText)
    }

    @Test
    fun `category-level fallback behavior works when primary recommendations unavailable`() {
        // Don't set up any specific products or insights to force fallback behavior
        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val homepageShortcutsTiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val expectedListOfTileText = listOf(
            "Bedding",
            "Bath",
            "Garden & Outdoor",
            "Cats",
            "Dogs",
            "Beverages",
            "Apparel",
            "Bracelets",
        )
        assertThat(homepageShortcutsTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(expectedListOfTileText)
    }

    private fun setUpCatNavResults(
        numOfProducts: Int = 2,
        filterKeys: List<String> = listOf(),
        categoryPathIdentifier: String? = null,
    ): List<ProductEvent> {
        val testBrand = testSetupHelper.createBrand()
        val testProducts = List(numOfProducts) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
                name = "$i",
                images = listOf(
                    Image(
                        token = Token.generate<TokenType.IMAGE>().id,
                        url = "https://images.com/product",
                        type = Image.Type.HERO,
                    ),
                ),
            )
        }

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier ?: NEW_PRODUCTS,
            filterKeys = filterKeys,
            results = testProducts.map { it.token },
            onlyNewProducts = false,
        )
        return testProducts
    }

    @Test
    fun `local brands shortcut links to Local Category`() {
        val products = setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val localCategory = retailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .first()
        localCategory.assertOnClickAndOnView(
            "CATEGORY",
            1,
            CategoryPathIdentifiers.LOCAL_PRODUCTS,
            "/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}",
        )
        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo("Local")
            assertThat(visualNavTile!!.subtitle).isEqualTo("California brands")
            assertThat(onClick.first().navigate!!.link).isEqualTo("/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}")
        }
        val expectedProductImages = products.take(2).map { it.images.selectPrimaryImage()!!.url }
        assertThat(listOfNotNull(localCategory.visualNavTile!!.firstImageUrl, localCategory.visualNavTile!!.secondImageUrl))
            .containsExactlyElementsOf(expectedProductImages)
    }

    @Test
    fun `custom shortcut links to the Custom category for retailers in treatment`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        val products = setUpCatNavResults(numOfProducts = 3, categoryPathIdentifier = CUSTOM_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val shortcuts = retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!
        val customTile = shortcuts.carouselComponent!!.tiles.single { it.visualNavTile!!.title == "Custom" }

        assertThat(shortcuts.onView.mapNotNull { it.assignSetting?.settingName }).contains(CUSTOM_HUB_261028.name)

        with(customTile) {
            assertThat(visualNavTile!!.subtitle).isEqualTo("Add your logo, text, or design")
            assertThat(onClick.first().navigate!!.link).isEqualTo("/category/${CategoryUrlIds.C1_CUSTOM_PRODUCTS}")
            assertThat(onView[0].recordCategoryNodesVisibility!!.categoryPathIdentifiers).containsExactly(CUSTOM_PRODUCTS)
            assertThat(onView[0].recordCategoryNodesVisibility!!.source).isEqualTo(HOMEPAGE_COMPONENT)
        }
        val expectedProductImages = products.take(2).map { it.images.selectPrimaryImage()!!.url }
        assertThat(listOfNotNull(customTile.visualNavTile!!.firstImageUrl, customTile.visualNavTile!!.secondImageUrl))
            .containsExactlyElementsOf(expectedProductImages)
    }

    @Test
    fun `custom shortcut comes right before local for retailers in treatment`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        setUpCatNavResults(numOfProducts = 3, categoryPathIdentifier = CUSTOM_PRODUCTS)
        setUpCatNavResults(numOfProducts = 3, categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val titles = retailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .map { it.visualNavTile!!.title }

        assertThat(titles).containsSequence("Custom", "Local")
        assertThat(titles.first()).isEqualTo("Custom")
    }

    @Test
    fun `custom shortcut is hidden for retailers in control`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, false)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        setUpCatNavResults(numOfProducts = 3, categoryPathIdentifier = CUSTOM_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val shortcuts = retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!

        assertThat(shortcuts.carouselComponent!!.tiles.map { it.visualNavTile!!.title }).doesNotContain("Custom")
        assertThat(shortcuts.onView.mapNotNull { it.assignSetting?.settingName }).contains(CUSTOM_HUB_261028.name)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `custom products search failure is logged for retailers in treatment`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestInfoAppender.reset()
        searchServiceClient.setServiceUnavailableForNextRequest()

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        retailer.getHomepageSDUIViewLayout()

        assertThat(TestInfoAppender.takeLastMessagesContaining(CUSTOM_PRODUCTS_UNAVAILABLE_LOG)).isNotEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `custom products are not searched for retailers in control`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, false)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestInfoAppender.reset()
        searchServiceClient.setServiceUnavailableForNextRequest()

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        retailer.getHomepageSDUIViewLayout()

        assertThat(TestInfoAppender.takeLastMessagesContaining(CUSTOM_PRODUCTS_UNAVAILABLE_LOG)).isEmpty()
    }

    @Test
    fun `custom shortcut is hidden and not assigned for retailers in treatment when the entrypoints toggle is off`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123, false)
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        setUpCatNavResults(numOfProducts = 3, categoryPathIdentifier = CUSTOM_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val shortcuts = retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!

        assertThat(shortcuts.carouselComponent!!.tiles.map { it.visualNavTile!!.title }).doesNotContain("Custom")
        assertThat(shortcuts.onView.mapNotNull { it.assignSetting?.settingName }).doesNotContain(CUSTOM_HUB_261028.name)
    }

    @Test
    fun `custom shortcut falls back to default images when there are no custom products`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getCustomBranch().nodes)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val shortcuts = retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!
        val customTile = shortcuts.carouselComponent!!.tiles.single { it.visualNavTile!!.title == "Custom" }

        assertThat(listOfNotNull(customTile.visualNavTile!!.firstImageUrl, customTile.visualNavTile!!.secondImageUrl))
            .containsExactly(
                "https://cdn.faire.com/fastly/9fc067072be59dbadd8210598b59b748759463ea6e8a0802b4a8753e70d410f8.png",
                "https://cdn.faire.com/fastly/e144c1e62e951ca7fa38925209b326f07e00477ffce966b6c8c6f067eca1fb1e.png",
            )
    }

    @Test
    fun `custom shortcut is hidden but still assigned for control retailers without custom products`() {
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, false)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val shortcuts = retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!

        assertThat(shortcuts.carouselComponent!!.tiles.map { it.visualNavTile!!.title }).doesNotContain("Custom")
        assertThat(shortcuts.onView.mapNotNull { it.assignSetting?.settingName }).contains(CUSTOM_HUB_261028.name)
    }

    @Test
    fun `NAM with US state shows Local title with state subtitle`() {
        val texasRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            state = LegacyStateOrProvince.TX,
        )
        setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(texasRetailer.token)
        val localCategory = texasRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .first()

        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo("Local")
            assertThat(visualNavTile!!.subtitle).isEqualTo("Texas brands")
            assertThat(onClick.first().navigate!!.link).isEqualTo("/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}")
        }
    }

    @Test
    fun `NAM with Canadian province shows Local title with province subtitle`() {
        val canadaRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            state = LegacyStateOrProvince.ON,
        )
        setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(canadaRetailer.token)
        val localCategory = canadaRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .first()

        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo("Local")
            assertThat(visualNavTile!!.subtitle).isEqualTo("Ontario brands")
            assertThat(onClick.first().navigate!!.link).isEqualTo("/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}")
        }
    }

    @Test
    fun `non-NAM with France shows Local title with country subtitle`() {
        val frenchRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            language = Language.FRA,
            state = null,
        )
        setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(frenchRetailer.token)
        val localCategory = frenchRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .first()

        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "categories.local"),
            )
            assertThat(visualNavTile!!.subtitle).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "layout.homepage_shortcuts.based_in_country_brands.france"),
            )
        }
    }

    @Test
    fun `non-NAM with Australia shows Local title with country subtitle`() {
        val australiaRetailer = retailerUserTesterFactory.create(
            country = Country.AUS,
            state = null,
        )
        setUpCatNavResults(numOfProducts = 3, filterKeys = listOf(), categoryPathIdentifier = LOCAL_PRODUCTS)
        testSetupHelper.refreshHomepageForRetailer(australiaRetailer.token)
        val localCategory = australiaRetailer
            .getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
            .first()

        with(localCategory) {
            assertThat(visualNavTile!!.title).isEqualTo("Local")
            assertThat(visualNavTile!!.subtitle).isEqualTo("Australian brands")
            assertThat(onClick.first().navigate!!.link).isEqualTo("/category/${CategoryUrlIds.C1_LOCAL_PRODUCTS}")
        }
    }

    private fun addLocalProductsToNavigationTree() {
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getLocalBranch().nodes)
    }

    private fun addImagesForCategoryNodes(pathIdentifiers: List<String>) {
        for (pathId in pathIdentifiers) {
            val node = testSetupHelper.serviceEventFixture.getCategoryTreeNode(pathId)
            testSetupHelper.serviceEventFixture.updateCategoryTreeNode(node.token) { event ->
                event.copy(
                    images = event.images + setOf(
                        Image(
                            token = Token.generate<IMAGE>().id,
                            url = "https://cdn.faire.com/$pathId-$SQUARE_CATEGORY_IMAGE_TAG",
                            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
                        ),
                        Image(
                            token = Token.generate<IMAGE>().id,
                            url = "https://cdn.faire.com/$pathId-$CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG",
                            tags = listOf(CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG),
                        ),
                    ),
                )
            }
        }
    }
}
