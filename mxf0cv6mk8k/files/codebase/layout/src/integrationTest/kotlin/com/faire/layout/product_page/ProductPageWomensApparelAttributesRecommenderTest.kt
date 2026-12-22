package com.faire.layout.product_page

import com.faire.app.AppHeaders
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.BOHEMIAN_CTA_PATH
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.BOHEMIAN_TITLE
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.IOS_COMPONENT_NAME
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.JEANS
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.MISSY_CTA_PATH
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.MISSY_TITLE
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.SHOP_JEANS_CTA_TEXT
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.WEB_COMPONENT_NAME
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.WEB_ORIGIN
import com.faire.layout.product_page.ProductPageWomensApparelFixture.Companion.WOMENS_JEANS_PATH_IDENTIFIER
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Real-page coverage for the product-page women's apparel "More {attribute} styles" carousel, served by
 * [ProductPageWomensApparelAttributesSduiProducerRecommender] on the native SDUI product page, including the
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] tile arm.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageWomensApparelAttributesRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fixture: ProductPageWomensApparelFixture

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        fixture.seed()
        retailerUser = retailerUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel showing elastic search results when setting is on`() {
        val jeansProduct = missyAndBohemianJeansProduct()
        fixture.buildProducts(10, fixture.missyFit)
        val bohemianTokens = fixture.buildProducts(10, fixture.bohemianAesthetic)

        with(retailerUser.webShopByCarousel(jeansProduct.token)!!) {
            assertThat(productTokens()).hasSize(10)
            assertThat(productTokens().toSet()).isEqualTo(bohemianTokens)
            assertThat(titleText()).isEqualTo(BOHEMIAN_TITLE)
            assertThat(ctaButton!!.text).isEqualTo(SHOP_JEANS_CTA_TEXT)
            assertThat(ctaLink()).isEqualTo(BOHEMIAN_CTA_PATH)
            assertThat(showsVerticalImagery()).isTrue()
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel works on SDUI carousel`() {
        val jeansProduct = missyAndBohemianJeansProduct()
        fixture.buildProducts(10, fixture.missyFit)
        val bohemianTokens = fixture.buildProducts(10, fixture.bohemianAesthetic)

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val component = retailerUser.getProductPageSDUIComponents(productToken = jeansProduct.token)
                .getComponentByName(IOS_COMPONENT_NAME)!!
            assertThat(component.isRequiredForInteractivity).isTrue()
            assertThat(component.layoutElement).isNull()

            with(component.carouselComponent!!) {
                assertThat(title!!.text).isEqualTo(BOHEMIAN_TITLE)
                assertThat(tiles).hasSize(10)
                assertThat(
                    tiles.mapToSet { it.productTile!!.product!!.product!!.token },
                ).isEqualTo(bohemianTokens)
                assertThat(tiles.mapNotNullToSet { it.productTile?.variant }).containsExactly(DISCOVERY_TILE)
                assertThat(ctaButton!!.onClick.single().navigate!!.link).isEqualTo("$WEB_ORIGIN$BOHEMIAN_CTA_PATH")

                val brandInfos = tiles.mapNotNull { it.productTile?.brandInfo }
                assertThat(brandInfos).hasSize(10)
                assertThat(brandInfos).allSatisfy { brandInfo ->
                    assertThat(brandInfo.token).isNotNull()
                    assertThat(brandInfo.name).isNotNull()
                    assertThat(brandInfo.minimumOrderAmount).isNotNull()
                }
            }
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `carousel emits renderable tiles with per-tile brand info when the evaluate experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val jeansProduct = missyAndBohemianJeansProduct()
        fixture.buildProducts(10, fixture.missyFit)
        val bohemianTokens = fixture.buildProducts(10, fixture.bohemianAesthetic)

        val carousel = retailerUser.getProductPageSDUIComponents(productToken = jeansProduct.token)
            .getComponentByName(WEB_COMPONENT_NAME)!!
            .carouselComponent!!

        assertThat(carousel.title?.text).isEqualTo(BOHEMIAN_TITLE)
        assertThat(carousel.ctaButton!!.text).isEqualTo(SHOP_JEANS_CTA_TEXT)
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken).isEqualTo(fixture.brand.token.id)
        }
        assertThat(carousel.tiles.mapToSet { it.renderableProductTile!!.metadata!!.productToken })
            .isEqualTo(bohemianTokens)
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel showing elastic search results when setting is on - Mobile`() {
        val jeansProduct = fixture.buildJeansProductWithAttributes(mapOf("Fit" to listOf("Missy", "Unisex")))

        // Missy Fit is higher priority than Unisex Fit
        val missyTokens = fixture.buildProducts(10, fixture.missyFit)
        fixture.buildProducts(10, fixture.unisexFit)

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val carousel = retailerUser.getProductPageSDUIComponents(productToken = jeansProduct.token)
                .carouselNamed(IOS_COMPONENT_NAME)!!

            assertThat(carousel.productTokens()).containsExactlyInAnyOrderElementsOf(missyTokens)
            assertThat(carousel.titleText()).isEqualTo(MISSY_TITLE)
            assertThat(carousel.ctaLink()).isEqualTo("$WEB_ORIGIN$MISSY_CTA_PATH")
            assertThat(carousel.showsVerticalImagery()).isTrue()
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel showing elastic search results when setting is on - French`() {
        val jeansProduct = fixture.buildJeansProductWithAttributes(mapOf("Fit" to listOf("Missy", "Unisex")))

        val frenchRetailerUser = retailerUserTesterFactory.create(language = LocaleKey.FRENCH.language)

        // Missy Fit is higher priority than Unisex Fit
        val missyTokens = fixture.buildProducts(10, fixture.missyFit)
        fixture.buildProducts(10, fixture.unisexFit)

        with(frenchRetailerUser.webShopByCarousel(jeansProduct.token)!!) {
            assertThat(productTokens()).containsExactlyInAnyOrderElementsOf(missyTokens)
            assertThat(titleText()).isEqualTo(
                stringTranslator.get(
                    LocaleKey.FRENCH,
                    "pdp_page.attribute_based_product_carousel.title",
                    "missy",
                ),
            )
            assertThat(ctaButton!!.text).isEqualTo(
                stringTranslator.get(
                    LocaleKey.FRENCH,
                    "categories.shop",
                    "fr_FR:Jeans",
                ),
            )
            assertThat(ctaLink()).isEqualTo(MISSY_CTA_PATH)
            assertThat(showsVerticalImagery()).isTrue()
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel defers to next highest priority attribute if not enough products`() {
        val jeansProduct = missyAndBohemianJeansProduct()

        // Bohemian Fit is higher priority than Missy Fit, but does not meet minimum # of products
        fixture.buildProducts(5, fixture.bohemianAesthetic)
        val missyTokens = fixture.buildProducts(10, fixture.missyFit)

        with(retailerUser.webShopByCarousel(jeansProduct.token)!!) {
            assertThat(productTokens()).hasSize(10)
            assertThat(productTokens().toSet()).isEqualTo(missyTokens)
            assertThat(titleText()).isEqualTo(MISSY_TITLE)
            assertThat(ctaButton!!.text).isEqualTo(SHOP_JEANS_CTA_TEXT)
            assertThat(ctaLink()).isEqualTo(MISSY_CTA_PATH)
            assertThat(showsVerticalImagery()).isTrue()
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel return null if no attributes tagged`() {
        val jeansProduct = fixture.buildJeansProductWithAttributes(mapOf())

        fixture.buildProducts(10, fixture.missyFit)
        fixture.buildProducts(10, fixture.unisexFit)

        assertThat(retailerUser.webShopByCarousel(jeansProduct.token)).isNull()
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel removes restricted products`() {
        val jeansProduct = missyAndBohemianJeansProduct()

        val brandForbidsOnline = testSetupHelper.createBrand(forbidsOnlineOnlyRetailers = true)
        fixture.buildProducts(5, fixture.missyFit, apparelBrand = brandForbidsOnline)

        val allowedBrand = testSetupHelper.createBrand(forbidsOnlineOnlyRetailers = false)
        val missyTokens = fixture.buildProducts(10, fixture.missyFit, apparelBrand = allowedBrand)

        val onlineRetailerUser = retailerUserTesterFactory.create(businessType = "ONLINE ONLY")

        with(onlineRetailerUser.webShopByCarousel(jeansProduct.token)!!) {
            assertThat(productTokens()).hasSize(10)
            assertThat(productTokens().toSet()).isEqualTo(missyTokens)
            assertThat(titleText()).isEqualTo(MISSY_TITLE)
            assertThat(ctaButton!!.text).isEqualTo(SHOP_JEANS_CTA_TEXT)
            assertThat(ctaLink()).isEqualTo(MISSY_CTA_PATH)
            assertThat(showsVerticalImagery()).isTrue()
        }
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel return null if product's attribute isn't allowlisted`() {
        // jean is tagged Fit:Dummy, but this attribute isn't allowlisted in the ApparelAttributeRankingProvider.
        val unmappedAttribute = testSetupHelper.createTaxonomyAttribute(name = "unmapped")
        val unmappedAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "unmapped",
            value = "dummy",
        )

        val jeansProduct = testSetupHelper.createProductForBrand(
            brandToken = fixture.brand.token,
            taxonomyType = JEANS,
            categories = listOf(WOMENS_JEANS_PATH_IDENTIFIER),
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = jeansProduct.token,
            brandToken = fixture.brand.token,
            taxonomyAttributeToken = unmappedAttribute.token,
            taxonomyAttributeValueToken = unmappedAttributeValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        val anotherJeansProduct = testSetupHelper.createProductForBrand(
            brandToken = fixture.brand.token,
            taxonomyType = JEANS,
            categories = listOf(WOMENS_JEANS_PATH_IDENTIFIER),
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = anotherJeansProduct.token,
            brandToken = fixture.brand.token,
            taxonomyAttributeToken = unmappedAttribute.token,
            taxonomyAttributeValueToken = unmappedAttributeValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        assertThat(retailerUser.webShopByCarousel(jeansProduct.token)).isNull()
    }

    @RunJobs(optInJobCategories = [LAYOUT])
    @Test
    fun `Shop By carousel return null if product is not women's apparel product`() {
        val menCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "men",
            englishDisplayName = "Men",
            treeLevel = 1,
        )
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = menCategory.token,
            categoryGroup = CategoryGroup.APPAREL,
            isAlcoholCategory = false,
        )
        val menApparelCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "men|apparel",
            englishDisplayName = "Apparel",
            parentNodeToken = menCategory.token,
            treeLevel = 2,
        )
        val shortsCategory = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "men|apparel|shorts",
            englishDisplayName = "Shorts",
            parentNodeToken = menApparelCategory.token,
            treeLevel = 3,
        )
        val joggersType = testSetupHelper.createTaxonomyType(name = "Joggers - Men's")
        testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = joggersType.token,
            treeNodeTokens = listOf(shortsCategory.token),
        )

        val shortsProduct = testSetupHelper.createProductForBrand(
            brandToken = fixture.brand.token,
            taxonomyType = "Joggers - Men's",
            categories = listOf("men|apparel|shorts"),
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = shortsProduct.token,
            brandToken = fixture.brand.token,
            taxonomyAttributeToken = fixture.fitAttribute.token,
            taxonomyAttributeValueToken = fixture.missyFit.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            pathIdentifier = "men|apparel|shorts",
            taxonomyAttributeToken = fixture.fitAttribute.token,
            sequence = 1,
        )

        // ensure there are enough products to fill carousel
        fixture.buildProducts(10, fixture.missyFit, taxonomyType = "Joggers - Men's")

        assertThat(retailerUser.webShopByCarousel(shortsProduct.token)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Shop By carousel product tiles have brand ratings`() {
        clock.setNow(DateTime(2019, 7, 29, 12, 0, 0))
        val jeansProduct = missyAndBohemianJeansProduct()
        fixture.buildProducts(10, fixture.missyFit)
        val bohemianBrand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = false)
        fixture.buildProducts(10, fixture.bohemianAesthetic, apparelBrand = bohemianBrand)
        testSetupHelper.createBrandReviewSummary(bohemianBrand.token, totalReviews = 10L, overallRating = 4f)

        assertThat(retailerUser.webShopByCarousel(jeansProduct.token)!!.brandRatingsByBrandToken())
            .containsExactlyEntriesOf(mapOf(bohemianBrand.token.id to "4.0"))
    }

    private fun RetailerUserTester.webShopByCarousel(productToken: Token<PRODUCT>): CarouselComponent? =
        getProductPageSDUIComponents(productToken = productToken).carouselNamed(WEB_COMPONENT_NAME)

    private fun missyAndBohemianJeansProduct(): ProductEvent =
        fixture.buildJeansProductWithAttributes(mapOf("Fit" to listOf("Missy"), "Aesthetic" to listOf("Bohemian")))
}
