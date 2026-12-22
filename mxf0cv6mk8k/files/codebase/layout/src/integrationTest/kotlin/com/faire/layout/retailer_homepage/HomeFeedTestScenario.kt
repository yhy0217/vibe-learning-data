package com.faire.layout.retailer_homepage

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.catalogs.products.ProductEvent
import com.faire.category.NavigationTreeTestFixtures
import com.faire.common.getDateTime
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.TestSetupHelper
import com.faire.layout.retailer_homepage.evergreen_based_recommenders.ShowroomEvergreenRecommenderTestUtils
import com.faire.layout.users.RetailerUserTester
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2024
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.Image
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Layout-native [TestScenario] for [HomeFeedTest]. Mirrors the monolith
 * `HomeFeedTestScenario`, but builds DB fixtures through [TestSetupHelper] (the layout test env has
 * no `BrandBuilder`/`ProductBuilder`/`PromotionalEventTestUtils`). Category-tree fixtures are
 * provided separately by [com.faire.layout.categories.CategoriesTestScenario] in the test's
 * `@BeforeEach` because [com.faire.scenario.TestScenarioRunner.setup] does not support nesting.
 *
 * Read-only feed fixtures (products for clicks, PYML, cart) are built here; the in-memory fake /
 * data-provider wiring that references these products stays in the test's `@BeforeEach`.
 */
internal class HomeFeedTestScenario(
    val retailerUser: RetailerUserTester,
    val retailerPreShowLaunchTime: DateTime,
    val eventStart: DateTime,
    val eventEnd: DateTime,
    val featuredPromotionalEvent: CurrentPromotionalEventResponse,
    val clickedProducts: List<ProductEvent>,
    val pymlProducts: List<ProductEvent>,
    val cartedProducts: List<ProductEvent>,
) {
    @Singleton
    class Factory @Inject internal constructor(
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val testSetupHelper: TestSetupHelper,
        private val showroomEvergreenRecommenderTestUtils: ShowroomEvergreenRecommenderTestUtils,
    ) {
        /**
         * Builds the feed fixtures. Must be called AFTER [com.faire.layout.categories.CategoriesTestScenario]
         * has seeded the category/navigation trees (this helper attaches images to those nodes). It is a
         * plain post-scenario builder rather than a [com.faire.scenario.TestScenario] because only one
         * scenario may run per test, and the category tree is the recorded scenario.
         */
        fun create(): HomeFeedTestScenario {
            // The category-tile fallback in homepage shortcuts links each category to its
            // navigation-tree node; without the navigation tree the recommender produces no tiles and
            // the empty HOMEPAGE_SHORTCUTS carousel is dropped. Mirrors the monolith scenario, which
            // seeded the navigation nodes via createImagesForCategoryAndNavigationNodes.
            testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.navigationTreeNodes)

            // Category tiles in homepage shortcuts require images on the category nodes.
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

            // Create a feed-eligible retailer. An address (country + state) is required for the
            // homepage shortcuts recommender to produce local/category shortcuts.
            val retailerUser = retailerUserTesterFactory.create(
                country = Country.USA,
                state = LegacyStateOrProvince.CA,
                language = Language.ENG,
            )
            testSetupHelper.createUser(
                userToken = retailerUser.getBasicUser().token!!.toToken(),
                retailerToken = retailerUser.token,
                firstName = "Test",
            )
            val orderedBrand = testSetupHelper.createBrand()
            testSetupHelper.createBrandOrder(
                retailerToken = retailerUser.token,
                brandToken = orderedBrand.token,
                state = BrandOrder.State.DELIVERED,
                deliveredAt = testSetupHelper.serviceEventFixture.clock.currentDateTime(),
            )

            showroomEvergreenRecommenderTestUtils.setUpShowroomEvergreenRecommender()

            val clickedProducts = List(3) {
                testSetupHelper.createProductForBrand(brandToken = testSetupHelper.createBrand().token)
            }
            val pymlProducts = List(10) { index ->
                testSetupHelper.createProductForBrand(
                    brandToken = testSetupHelper.createBrand().token,
                    name = "PYML product $index",
                )
            }

            // Products that will be put in the retailer's cart (read-only across tests). The cart
            // itself is wired via the in-memory streaming feature store in the test's @BeforeEach.
            val cartedProducts = List(3) {
                testSetupHelper.createProductForBrand(brandToken = testSetupHelper.createBrand().token)
            }

            // Market set up. createPromotionalEvent writes the event into the
            // ALL_PROMOTIONAL_EVENTS_CONFIGURATION setting (via savePromotionalEvent), so no separate
            // settings write is needed. The event starts well in the future so that the default test
            // window (clock set to retailerPreShowLaunchTime - 2 days) is outside the active market.
            // A non-null style + hero images are required: the market hero banner recommender runs
            // during homepage compilation and dereferences the event style, so a null style throws.
            val now = testSetupHelper.serviceEventFixture.clock.currentDateTime()
            val featuredPromotionalEvent = testSetupHelper.createPromotionalEvent(
                overrideLegacyEventType = FAIRE_MARKET_JULY_2024,
                startAt = now.plusDays(10),
                endAt = now.plusDays(12),
                mainStyle = CurrentPromotionalEventResponse.PromotionalEvent.Style(
                    layoutElementColors = ConfigurableLayoutElementColors(
                        mainTextColor = "#FFFFFF",
                        descriptionTextColor = "#FFFFFF",
                        backgroundColor = "#111111",
                    ),
                ),
                images = CurrentPromotionalEventResponse.PromotionalEvent.Images(
                    desktopHomepageLogoImage = Image(url = "https://cdn.faire.com/hero-logo.png"),
                    webHomepageFooterIconImage = Image(url = "https://cdn.faire.com/hero-footer.png"),
                ),
            )
            val eventStart = featuredPromotionalEvent.startAt!!.toDateTime()
            val eventEnd = featuredPromotionalEvent.endAt!!.toDateTime()
            val retailerPreShowLaunchTime = featuredPromotionalEvent.retailerPreShowLaunchTime!!.getDateTime()

            return HomeFeedTestScenario(
                retailerUser = retailerUser,
                retailerPreShowLaunchTime = retailerPreShowLaunchTime,
                eventStart = eventStart,
                eventEnd = eventEnd,
                featuredPromotionalEvent = featuredPromotionalEvent,
                clickedProducts = clickedProducts,
                pymlProducts = pymlProducts,
                cartedProducts = cartedProducts,
            )
        }

        private fun addImagesForCategoryNodes(pathIdentifiers: List<String>) {
            for (pathId in pathIdentifiers) {
                val node = testSetupHelper.serviceEventFixture.getCategoryTreeNode(pathId)
                val nodeId = pathId.replace("|", "_")
                testSetupHelper.serviceEventFixture.updateCategoryTreeNode(node.token) { event ->
                    event.copy(
                        images = event.images + setOf(
                            Image(
                                token = "i_${nodeId}_sq",
                                url = "https://cdn.faire.com/$pathId-$SQUARE_CATEGORY_IMAGE_TAG",
                                tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
                            ),
                            Image(
                                token = "i_${nodeId}_bc",
                                url = "https://cdn.faire.com/$pathId-$CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG",
                                tags = listOf(CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG),
                            ),
                        ),
                    )
                }
            }
        }
    }
}
