package com.faire.layout.homepage

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.selectPrimaryImage
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselVariant
import com.faire.proto.data.Component
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.retailers.insights.RetailerBrandInsightContent
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageShortcutsBrandInsightsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var homepageShortcutsRecommenderTestUtils: HomepageShortcutsRecommenderTestUtils

    @Inject
    private lateinit var inferencePipelineServiceClient: FakeInferencePipelineServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailer = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailer.getBasicUser().token!!.toToken(),
            retailerToken = retailer.token,
            firstName = "Test",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can generate brand insight carousel tiles`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        val (healthSnackBrand, healthSnackProducts) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand",
            retailer = retailer,
        )
        val (brand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand", retailer = retailer, advanceDays = 0L)
        val (espressoBrand, espressoProducts) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Espresso Brand", retailer = retailer)

        setupBrandTestEmbeddings(
            brands = listOf(espressoBrand, healthSnackBrand, brand),
        )
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        with(retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertCarouselComponent(this, expectedTileCount = 8)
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
            val expectedPrimaryTextList = listOf(
                "Brand updates",
                "Espresso Brand",
                "Healthy Snacks Brand",
                // rest of categories (from layout service's category tree fixture)
                "Bedding",
                "Bath",
                "Garden & Outdoor",
                "Cats",
                "Dogs",
            )
            assertThat(tiles.map { it.visualNavTile!!.title })
                .containsExactlyElementsOf(expectedPrimaryTextList)

            val insightTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

            for (tile in insightTiles) {
                assertThat(tile.loggingData!!.instanceIdentifier).isNotNull()
                assertThat(tile.visualNavTile!!.subtitle).isEqualTo("New products")
                if (tile.visualNavTile!!.title == "Healthy Snacks Brand") {
                    assertThat(
                        listOfNotNull(tile.visualNavTile!!.firstImageUrl, tile.visualNavTile!!.secondImageUrl),
                    ).containsExactlyInAnyOrderElementsOf(
                        healthSnackProducts.take(2).map { it.images.selectPrimaryImage()!!.url!! },
                    )
                    tile.assertOnClickAndOnView(
                        "BRAND_INSIGHT",
                        3,
                        healthSnackBrand.token.id,
                        "/brand/${healthSnackBrand.token.id}?filters=category%3ANew%20Arrivals",
                    )
                } else {
                    tile.assertOnClickAndOnView(
                        "BRAND_INSIGHT",
                        2,
                        espressoBrand.token.id,
                        "/brand/${espressoBrand.token.id}?filters=category%3ANew%20Arrivals",
                    )
                    assertThat(
                        listOfNotNull(tile.visualNavTile!!.firstImageUrl, tile.visualNavTile!!.secondImageUrl),
                    ).containsExactlyInAnyOrderElementsOf(
                        espressoProducts.take(2).map { it.images.selectPrimaryImage()!!.url!! },
                    )
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `will not show the same brand as both insights`() {
        val (otherBrand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Becomes Brand Insight Link",
            retailer = retailer,
            numOfProducts = 1,
            advanceDays = 1L,
        )

        val (brand, products) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand",
            retailer = retailer,
            numOfProducts = 1,
            advanceDays = 1L,
        )

        // Create a sale insight for the same brand
        createCatalogFlatDiscountBrandPromo(brand.token, discountCents = 100)
        clock.advance(1, TimeUnit.DAYS)

        setupBrandTestEmbeddings(brands = listOf(brand, otherBrand))
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val insightTiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(insightTiles).hasSize(1)
        // With distinctBy, only one insight per brand should be shown
        // The sale insight should be shown (not the new products insight)
        assertThat(
            listOfNotNull(
                insightTiles.single().visualNavTile!!.firstImageUrl,
                insightTiles.single().visualNavTile!!.secondImageUrl,
            ),
        ).containsAll(
            products.map { it.images.selectPrimaryImage()!!.url!! },
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand insight link shows tiered count when there are 5 plus updates`() {
        repeat(7) { i ->
            homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Brand $i", retailer = retailer, advanceDays = 0L)
        }
        clock.advance(1, TimeUnit.DAYS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles

        val insightLinkTile = tiles.single { it.onClick[0].navigate!!.link!!.contains("/my-brands") }

        assertThat(insightLinkTile.visualNavTile!!.subtitle).isEqualTo("5+ new")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `if not enough data can generate only a link to brand updates`() {
        homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Healthy Snacks Brand", retailer = retailer)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        assertThat(tiles).noneMatch { it.onClick[0].navigate!!.link!!.startsWith("/brand") }
        assertThat(tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/my-brands") }).hasSize(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `generating the element is idempotent`() {
        homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Healthy Snacks Brand", retailer = retailer)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        assertThat(tiles).noneMatch { it.onClick[0].navigate!!.link!!.startsWith("/brand") }
        assertThat(tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/my-brands") }).hasSize(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `the max to show is two insights and the update link`() {
        homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Healthy Snacks Brand", retailer = retailer)

        // if more than 3, 3 most recent get hidden for dedupping
        // so now we would expect 4 to show if there wasn't a cap of 3 brand insight tiles
        repeat(6) { i ->
            homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand $i", retailer = retailer, advanceDays = 1L)
        }
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles
        assertThat(tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }).hasSize(2)
        assertThat(tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/my-brands") }).hasSize(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `if not enough products show 2 images from 1 product in brand insights`() {
        val expectedImageUrls = listOf("https://images.com/image1.0", "https://images.com/image2.0")

        val (brand1, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand",
            retailer = retailer,
            numOfProducts = 1,
            namesOfImages = listOf("image1", "image2"),
            advanceDays = 1L,
        )

        val (brand2, products2) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand 1",
            retailer = retailer,
            numOfProducts = 2,
            advanceDays = 1L,
        )
        val (brand3, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand replaced with insights", retailer = retailer, advanceDays = 1L)

        setupBrandTestEmbeddings(
            brands = listOf(brand2, brand1, brand3),
        )
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(
            tiles.map { listOfNotNull(it.visualNavTile!!.firstImageUrl, it.visualNavTile!!.secondImageUrl) },
        ).containsExactly(
            products2.map { it.images.selectPrimaryImage()!!.url!! },
            expectedImageUrls,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Hide 3 brand insights if there are more than 3 to deduplicate insights carousel`() {
        homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand", retailer = retailer, advanceDays = 0L)
        val (_, products1) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand",
            retailer = retailer,
            numOfProducts = 2,
        )

        val (_, products2) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand 1",
            retailer = retailer,
            numOfProducts = 2,
        )

        repeat(3) { i ->
            homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand $i", retailer = retailer, advanceDays = 0L)
        }
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(
            tiles.map { listOfNotNull(it.visualNavTile!!.firstImageUrl, it.visualNavTile!!.secondImageUrl) },
        ).containsExactly(
            products2.map { it.images.selectPrimaryImage()!!.url!! },
            products1.map { it.images.selectPrimaryImage()!!.url!! },
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brands in brand insights are properly ranked`() {
        val (brand1, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Healthy Snacks Brand", retailer = retailer, advanceDays = 1L)
        val (brand2, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Espresso Brand", retailer = retailer, advanceDays = 1L)
        val (brand3, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "Belly Rings Brand", retailer = retailer, advanceDays = 1L)

        setupBrandTestEmbeddings(
            brands = listOf(brand2, brand1, brand3),
        )
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val insightTiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        val primaryTextList = listOf(
            "Espresso Brand",
            "Healthy Snacks Brand",
        )
        assertThat(insightTiles.map { it.visualNavTile!!.title })
            .containsExactlyElementsOf(primaryTextList)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `sales can be shown in shortcuts`() {
        settingsMutator.writeSingleValue(REMOVE_HP_WELCOME_MESSAGE_260309, false)
        val (healthSnackBrand, healthSnackProducts) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Healthy Snacks Brand",
            retailer = retailer,
            numOfProducts = 1,
            namesOfImages = listOf("image1", "image2"),
        )

        val (espressoBrand, espressoProducts) = homepageShortcutsRecommenderTestUtils
            .setUpInsightProducts(brandName = "Espresso Brand", retailer = retailer, numOfProducts = 2)
        // so the products are no longer new
        clock.advance(45, TimeUnit.DAYS)

        val (brand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand", retailer = retailer, advanceDays = 0L)
        createCatalogFlatDiscountBrandPromo(espressoBrand.token, discountCents = 100)
        val productPromoCollection = testSetupHelper.createProductBrandPromo(
            productToken = healthSnackProducts.first().token,
            brandToken = healthSnackBrand.token,
            discountBps = 30_00L,
        )
        // Create the NEW_PROMOTION insight for the product promo
        testSetupHelper.createRetailerBrandInsight(
            brandToken = healthSnackBrand.token,
            retailerToken = retailer.token,
            type = RetailerBrandInsight.InsightType.NEW_PROMOTION,
            content = gson.toJson(
                RetailerBrandInsightContent.NewPromotionContent(
                    brandPromoCollectionToken = productPromoCollection.token,
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)

        setupBrandTestEmbeddings(
            brands = listOf(espressoBrand, healthSnackBrand, brand),
        )
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        with(retailer.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_SHORTCUTS)!!) {
            assertCarouselComponent(this, expectedTileCount = 8)
            val tiles = carouselComponent!!.tiles
            val expectedPrimaryTextList = listOf(
                "Brand updates",
                "Espresso Brand",
                "Healthy Snacks Brand",
                // rest of categories (from layout service's category tree fixture)
                "Bedding",
                "Bath",
                "Garden & Outdoor",
                "Cats",
                "Dogs",
            )
            assertThat(tiles.map { it.visualNavTile!!.title })
                .containsExactlyElementsOf(expectedPrimaryTextList)

            val insightTiles = tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

            for (tile in insightTiles) {
                assertThat(tile.loggingData!!.instanceIdentifier).isNotNull()
                assertThat(tile.visualNavTile!!.subtitle).isEqualTo("On sale")
                if (tile.visualNavTile!!.title == "Healthy Snacks Brand") {
                    assertThat(
                        listOfNotNull(tile.visualNavTile!!.firstImageUrl, tile.visualNavTile!!.secondImageUrl),
                    ).containsExactlyInAnyOrderElementsOf(
                        healthSnackProducts.single().images.map { it.url },
                    )
                    tile.assertOnClickAndOnView(
                        "BRAND_INSIGHT_PRODUCT_SALE",
                        3,
                        healthSnackBrand.token.id,
                        "/brand/${healthSnackBrand.token.id}?filters=category%3ASale",
                    )
                } else {
                    tile.assertOnClickAndOnView(
                        "BRAND_INSIGHT_BRAND_SALE",
                        2,
                        espressoBrand.token.id,
                        "/brand/${espressoBrand.token.id}",
                    )
                    assertThat(
                        listOfNotNull(tile.visualNavTile!!.firstImageUrl, tile.visualNavTile!!.secondImageUrl),
                    ).containsExactlyInAnyOrderElementsOf(
                        espressoProducts.take(2).map { it.images.selectPrimaryImage()!!.url!! },
                    )
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `the same brand cannot be in multiple shortcuts`() {
        val (espressoBrand, products) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Espresso Brand",
            retailer = retailer,
            numOfProducts = 2,
        )

        createCatalogFlatDiscountBrandPromo(espressoBrand.token, discountCents = 100)

        val (brand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(brandName = "brand", retailer = retailer, advanceDays = 1L)

        setupBrandTestEmbeddings(
            brands = listOf(espressoBrand, brand),
        )
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val insightTiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(insightTiles).hasSize(1)
        assertThat(
            listOfNotNull(
                insightTiles.single().visualNavTile!!.firstImageUrl,
                insightTiles.single().visualNavTile!!.secondImageUrl,
            ),
        ).containsExactlyInAnyOrderElementsOf(
            (products).map { it.images.selectPrimaryImage()!!.url!! },
        )
    }

    private fun assertCarouselComponent(
        component: Component,
        expectedTitle: String = "Welcome back, Test",
        expectedVariant: CarouselVariant = CarouselVariant.CAROUSEL_VARIANT_DYNAMIC_TWO_ROW,
        expectedTileCount: Int? = null,
    ) {
        assertThat(component.loggingData!!.componentType).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL.name)
        assertThat(component.carouselComponent!!.title!!.text).isEqualTo(expectedTitle)
        assertThat(component.carouselComponent!!.variant).isEqualTo(expectedVariant)
        if (expectedTileCount != null) {
            assertThat(component.carouselComponent!!.tiles).hasSize(expectedTileCount)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand insight tile is not shown when insight expires`() {
        // Create 3 brands so that after dropLast(1) for the link tile, we get 2 brand tiles
        val (brand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Test Brand",
            retailer = retailer,
            numOfProducts = 2,
            advanceDays = 0L,
        )

        val (espressoBrand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Espresso Brand",
            retailer = retailer,
            numOfProducts = 2,
            advanceDays = 0L,
        )

        val (thirdBrand, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Third Brand",
            retailer = retailer,
            numOfProducts = 2,
            advanceDays = 0L,
        )

        setupBrandTestEmbeddings(brands = listOf(brand, espressoBrand, thirdBrand))

        // Advance past insight creation but before expiry (default expiresAt = +7 days)
        clock.advance(1, TimeUnit.DAYS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tilesBeforeExpiration = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(tilesBeforeExpiration).hasSize(2)

        // Advance past the expiry (7 days from creation)
        clock.advance(10, TimeUnit.DAYS)
        testSetupHelper.refreshHomepageForRetailer(retailer.token)

        val tilesAfterExpiration = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        assertThat(tilesAfterExpiration).isEmpty()
    }

    private fun setupBrandTestEmbeddings(
        brands: List<BrandEvent>,
    ) {
        val scoreMap = brands.reversed().mapIndexed { index, brand ->
            Pair(brand.token, 0.01 * index)
        }.toMap()
        inferencePipelineServiceClient.brandScores = { scoreMap }
    }

    private fun createCatalogFlatDiscountBrandPromo(
        brandToken: Token<BRAND>,
        discountCents: Long,
        code: String = "SUMMER2020",
    ) {
        val promoCollection = testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.TIERED,
            code = code,
            endAt = clock.currentDateTime().plusYears(1),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountCents = discountCents,
                    minimumAmount = FaireMoney(amountCents = discountCents, currency = "USD"),
                ),
            ),
        )
        // Create the NEW_PROMOTION insight that the backend would create via a background job
        testSetupHelper.createRetailerBrandInsight(
            brandToken = brandToken,
            retailerToken = retailer.token,
            type = RetailerBrandInsight.InsightType.NEW_PROMOTION,
            content = gson.toJson(
                RetailerBrandInsightContent.NewPromotionContent(
                    brandPromoCollectionToken = promoCollection.token,
                ),
            ),
        )
    }
}
