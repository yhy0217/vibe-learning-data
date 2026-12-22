package com.faire.layout.retailer_homepage

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.category.NavigationTreeTestFixtures
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.languages.Language
import com.faire.proto.rfc3339.Timestamp
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.InternationalRetailerSetting.APP_MIGRATION_AVAILABLE
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@MiskTest(startService = true)
internal class RetailerHomepageCalculatorServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.navigationTreeNodes)

        retailerUser = retailerUserTesterFactory.create(
            country = Country.USA,
            state = LegacyStateOrProvince.CA,
            language = Language.ENG,
        )
        testSetupHelper.createUser(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerToken = retailerUser.token,
            firstName = "Test",
        )

        settingsMutator.writeSingleValue(APP_MIGRATION_AVAILABLE, true)
        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)

        // Category tiles require images to be attached to the category nodes.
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
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Calculator homepage elements are generated based on template`() {
        refreshLayoutElements(retailerUser)

        val homepageComponents = retailerUser.getHomepageSDUIViewLayout().getComponents()
        assertThat(homepageComponents.map { it.loggingData?.componentName }).contains(OnClickEventNames.HOMEPAGE_SHORTCUTS)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Homepage updates work on first run`() {
        refreshLayoutElements(retailerUser)

        val components = retailerUser.getHomepageSDUIViewLayout().getComponents()
        assertThat(components).isNotEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Homepage top of fold experiment homepage template change`() {
        createBrandsWithCategorizedProducts(
            taxonomyType = "Bath Mat",
            country = Country.FRA,
        )

        // recently viewed products
        val recentlyViewedProducts = List(5) {
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand().token,
                taxonomyType = "Icing",
            )
        }
        streamingFeatureStoreServiceClient.setClickedProducts(
            recentlyViewedProducts.map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )

        refreshLayoutElements(retailerUser)

        val homepageComponents = retailerUser.getHomepageSDUIViewLayout().getComponents()
        val recentlyViewedCarouselIndex = homepageComponents.indexOfFirst {
            it.loggingData?.componentName == RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
        }
        val homepageShortcutsCarouselIndex = homepageComponents.indexOfFirst {
            it.loggingData?.componentName == OnClickEventNames.HOMEPAGE_SHORTCUTS
        }
        assertThat(homepageShortcutsCarouselIndex).isEqualTo(0)
        assertThat(recentlyViewedCarouselIndex).isEqualTo(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shortcuts are hidden on mobile but shown with a welcome message on desktop`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)

        refreshLayoutElements(retailerUser)

        val shortcutsInLayout = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(OnClickEventNames.HOMEPAGE_SHORTCUTS)
        }
        assertThat(shortcutsInLayout).isNull()

        val desktopShortcut = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(OnClickEventNames.HOMEPAGE_SHORTCUTS)
        with(desktopShortcut!!) {
            assertThat(carouselComponent!!.title!!.text).isEqualTo("Welcome to Faire, Test")
            assertThat(loggingData!!.componentType).isEqualTo(TWO_ROW_IMAGE_FAN_TILE_CAROUSEL.name)
        }
    }

    private fun refreshLayoutElements(retailer: RetailerUserTester) {
        testSetupHelper.refreshHomepageForRetailer(retailer.token)
    }

    private fun createBrandsWithCategorizedProducts(
        taxonomyType: String,
        country: Country,
    ) {
        repeat(5) {
            val brand = testSetupHelper.createBrand(
                firstActiveAt = clock.currentDateTime(),
                score = 5L,
                basedInCountry = country,
                shipsFromCountry = country,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = taxonomyType,
            )
        }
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
