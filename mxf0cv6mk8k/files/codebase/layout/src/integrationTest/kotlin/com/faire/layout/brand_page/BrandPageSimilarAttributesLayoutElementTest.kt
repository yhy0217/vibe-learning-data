package com.faire.layout.brand_page

import com.faire.app.AppHeaders
import com.faire.brand.reviews.CoreBrandReviewSettings
import com.faire.brands.BrandEvent
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.ranking.brandpagebrandcarousel.FakeBrandPageBrandCarouselCandidateScorerFactory
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.shop_by_attributes.SimilarAttributeBrandsDynamoBackendDataProvider
import com.faire.layout.shop_by_attributes.TopProductAttributesForBrandsDynamoBackendDataProvider
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class BrandPageSimilarAttributesLayoutElementTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var similarAttributeBrandsProvider: SimilarAttributeBrandsDynamoBackendDataProvider

    @Inject
    private lateinit var brandToTopApparelAttributesProvider: TopProductAttributesForBrandsDynamoBackendDataProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var brandPageBrandCarouselCandidateScorerFactory: FakeBrandPageBrandCarouselCandidateScorerFactory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var apparelBrand: BrandEvent
    private lateinit var bohemianBrands: List<BrandEvent>
    private lateinit var bohemianBrandTokens: List<String>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        apparelBrand = createApparelBrand()
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandToTopApparelAttributesProvider,
            keyToValue = mapOf(apparelBrand.token.id to listOf("Aesthetic:Bohemian")),
        )
        bohemianBrands = List(20) {
            val brand = createApparelBrand()
            testSetupHelper.createProductForBrand(brand.token)
            brand
        }
        bohemianBrandTokens = bohemianBrands.map { it.token.id }
        brandPageBrandCarouselCandidateScorerFactory.scores = bohemianBrandTokens.mapIndexed { index, brandToken ->
            brandToken.toToken<BRAND>() to 1 - 0.01 * index
        }.toMap()

        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(apparelBrand.token.id to bohemianBrandTokens),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `SDUI content can be returned`() {
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val component = retailerUser.getBrandPageSDUIComponents(apparelBrand.token)
                .content
                .first()
                .directComponents()
                .single { it.loggingData!!.componentName == "ios_brands_with_similar_styles_Aesthetic:Bohemian_carousel" }
            with(component) {
                assertThat(isRequiredForInteractivity).isFalse()
                assertThat(loggingData!!.componentPosition).isEqualTo(1)
                assertThat(layoutElement).isNull()
                assertThat(carouselComponent!!.tiles.mapToSet { it.brandTile!!.brand!!.token }).containsExactlyInAnyOrderElementsOf(
                    bohemianBrandTokens,
                )
                assertThat(carouselComponent!!.title!!.text).isEqualTo("Brands with similar styles")
            }

            assertThat(
                retailerUser.getBrandPage(
                    apparelBrand.token,
                    carouselsToReturn = NOT_BOTTOM_CAROUSELS,
                ).layoutElements,
            ).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `content should be correct for mobile app`() {
        actionScopedRequestInformationProvider.asMobileClient {
            with(retailerUser.getBrandPage(apparelBrand.token).layoutElements.single()) {
                assertThat(type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
                assertThat(placement).isEqualTo(BOTTOM)
                assertThat(onClickEventName).isEqualTo("android_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
                assertThat(mainText).isEqualTo("Brands with similar styles")
                assertThat(layoutElementData.map { it.brandTile!!.token })
                    .containsExactlyInAnyOrderElementsOf(bohemianBrandTokens)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `content for brands with same attribute carousel is correct`() {
        with(retailerUser.getBrandPage(apparelBrand.token).layoutElements.single()) {
            assertThat(type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(BOTTOM)
            assertThat(onClickEventName).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
            assertThat(mainText).isEqualTo("Brands with similar styles")
            assertThat(layoutElementData.map { it.brandTile!!.token })
                .containsExactlyInAnyOrderElementsOf(bohemianBrandTokens)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should not return brands with same attribute carousel for non apparel brands`() {
        val nonApparelBrand = testSetupHelper.createBrand()
        assertThat(retailerUser.getBrandPage(nonApparelBrand.token).layoutElements).isEmpty()
        assertThat(
            retailerUser.getBrandPage(apparelBrand.token).layoutElements.single().onClickEventName,
        ).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel should contain maximum 20 brands`() {
        val apparelBrandToken = apparelBrand.token.id
        bohemianBrandTokens += testSetupHelper.createBrand(primaryCategory = APPAREL).token.id
        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(
                apparelBrandToken to bohemianBrandTokens,
            ),
        )
        assertThat(similarAttributeBrandsProvider.get(setOf(apparelBrandToken))[apparelBrandToken]).hasSize(21)
        val brandTokensForCarousel = retailerUser.getBrandPage(apparelBrandToken.toToken())
            .layoutElements
            .single()
            .layoutElementData
            .map { it.brandTile!!.token }
        assertThat(brandTokensForCarousel).hasSize(20)
        assertThat(brandTokensForCarousel).isSubsetOf(bohemianBrandTokens)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should not return brand carousel if less than 5 brands have the same attribute value`() {
        val preppyBrand = testSetupHelper.createBrand(primaryCategory = APPAREL)
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandToTopApparelAttributesProvider,
            keyToValue = mapOf(
                apparelBrand.token.id to listOf("Aesthetic:Bohemian"),
                preppyBrand.token.id to listOf("Aesthetic:Preppy"),
            ),
        )

        bohemianBrandTokens = bohemianBrandTokens.take(5)
        val preppyBrandTokens = List(4) {
            testSetupHelper.createBrand(primaryCategory = APPAREL).token.id
        }
        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(
                apparelBrand.token.id to bohemianBrandTokens,
                preppyBrand.token.id to preppyBrandTokens,
            ),
        )

        // 5 brands have Bohemian aesthetic attribute, should return brand carousel
        val brandTokensForBohemianAestheticCarousel = retailerUser.getBrandPage(apparelBrand.token)
            .layoutElements
            .single()
            .layoutElementData
            .map { it.brandTile!!.token }
        assertThat(brandTokensForBohemianAestheticCarousel).hasSize(5)
        assertThat(brandTokensForBohemianAestheticCarousel).containsExactlyInAnyOrderElementsOf(bohemianBrandTokens)

        // only 4 brands have preppy aesthetic attribute, should not return brand with same attribute carousel
        assertThat(retailerUser.getBrandPage(preppyBrand.token).layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should pick attribute with highest ranking and return brand with default brand image`() {
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandToTopApparelAttributesProvider,
            keyToValue = mapOf(apparelBrand.token.id to listOf("Aesthetic:Preppy", "Aesthetic:Bohemian")),
        )
        setUpSimilarAttributeProducts()
        // pick attribute with the highest ranking
        assertThat(brandToTopApparelAttributesProvider.getBrandAttribute(apparelBrand.token.id)).isEqualTo("Aesthetic:Bohemian")

        with(retailerUser.getBrandPage(apparelBrand.token).layoutElements.single()) {
            assertThat(onClickEventName).isEqualTo("web_brands_with_similar_styles_Aesthetic:Bohemian_carousel")
            assertThat(layoutElementData).allMatch { data ->
                data.brandTile!!.image!!.url!!.startsWith("https://cdn.faire.com/brands/squared-images/")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand tiles should display rating`() {
        // ensure our brand reviews are picked up
        settingsMutator.writeSingleValue(CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2)

        val apparelBrandToken = apparelBrand.token.id
        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(apparelBrandToken to bohemianBrandTokens),
        )

        // Submit reviews
        val ratingBohemianBrand = bohemianBrands.first()
        val brandsToNumReviews = mapOf(ratingBohemianBrand to 2, bohemianBrands.last() to 1)
        for ((brand, numReviews) in brandsToNumReviews) {
            testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = numReviews.toLong(), overallRating = 4f)
        }

        // Check that the brand with 2 reviews has the rating populated while all others do not
        val retailerUser = retailerUserTesterFactory.create()
        with(
            retailerUser.getBrandPage(apparelBrandToken.toToken())
                .layoutElements
                .single(),
        ) {
            assertThat(layoutElementData.filter { it.brandTile?.token != ratingBohemianBrand.token.id })
                .allSatisfy { assertThat(it.brandTile?.avgBrandReviewRating).isNull() }
            assertThat(
                layoutElementData.single { it.brandTile?.token == ratingBohemianBrand.token.id }
                    .brandTile
                    ?.avgBrandReviewRating,
            ).isEqualTo("4.0")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel should not include current brand`() {
        val apparelBrandToken = apparelBrand.token.id
        bohemianBrandTokens = bohemianBrandTokens.take(19) + apparelBrandToken
        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(apparelBrandToken to bohemianBrandTokens),
        )
        val brandTiles = retailerUser
            .getBrandPage(apparelBrandToken.toToken())
            .layoutElements
            .single()
            .layoutElementData
            .map { it.brandTile }
        assertThat(brandTiles).hasSize(19)
        assertThat(brandTiles).noneMatch { it!!.token == apparelBrandToken }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return brand carousel when brand doesn't have brand attribute`() {
        val brandTokenForSimilarAttributeBrand = createApparelBrand().token.id
        setUpSimilarAttributeProducts()
        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(brandTokenForSimilarAttributeBrand to bohemianBrandTokens),
        )

        // verify that there is no attribute assigned to current brand
        assertThat(brandToTopApparelAttributesProvider.getBrandAttribute(brandTokenForSimilarAttributeBrand)).isNull()

        with(retailerUser.getBrandPage(brandTokenForSimilarAttributeBrand.toToken()).layoutElements.single()) {
            assertThat(onClickEventName).isEqualTo("web_brands_with_similar_styles_carousel")
            assertThat(layoutElementData.map { it.brandTile!!.token }).containsExactlyInAnyOrderElementsOf(bohemianBrandTokens)
            assertThat(layoutElementData).allMatch { data ->
                data.brandTile!!.image!!.url!!.startsWith("https://cdn.faire.com/brands/squared-images/")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brands in the carousel are ranked`() {
        // setup some specific order of brands
        val expectedRankedTokens = listOf(
            bohemianBrandTokens[1],
            bohemianBrandTokens[2],
            bohemianBrandTokens[0],
        ) + bohemianBrandTokens.drop(3).reversed()

        brandPageBrandCarouselCandidateScorerFactory.scores =
            expectedRankedTokens.mapIndexed { index, brandToken ->
                brandToken.toToken<BRAND>() to 1 - 0.01 * index
            }.toMap()

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val component = retailerUser.getBrandPageSDUIComponents(apparelBrand.token)
                .content
                .first()
                .directComponents()
                .single { it.loggingData!!.componentName == "ios_brands_with_similar_styles_Aesthetic:Bohemian_carousel" }
            assertThat(component.carouselComponent!!.tiles.map { it.brandTile!!.brand!!.token }).containsExactlyElementsOf(
                expectedRankedTokens,
            )
        }
    }

    private fun setUpSimilarAttributeProducts() {
        // set up brands and products with attribute
        val brands = List(5) {
            val brand = createApparelBrand()
            testSetupHelper.createProductForBrand(
                brand.token,
                categories = listOf("women|apparel_2"),
                taxonomyType = "Raincoat - Women's",
            )
            testSetupHelper.createProductForBrand(brand.token)
            brand
        }
        bohemianBrandTokens = brands.map { it.token.id } + bohemianBrandTokens.take(6)

        dataProviderTester.insertIntoDynamo(
            dataProvider = similarAttributeBrandsProvider,
            keyToValue = mapOf(apparelBrand.token.id to bohemianBrandTokens),
        )
    }

    private fun createApparelBrand(): BrandEvent {
        val brand = testSetupHelper.createBrand(primaryCategory = APPAREL)
        testSetupHelper.setBrandAudience(brand.token, isApparel = true)

        return brand
    }
}
