package com.faire.layout.actions

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_BRAND_251126
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126
import com.faire.brand.reviews.CoreBrandReviewSettings
import com.faire.brand.updateBrand
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.LayoutSetting
import com.faire.layout.SimilarBrandsTestHelper
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.ViewLayout
import com.faire.proto.geo.GeoConstraint
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.faire.webserver.subdomains.TestFaireDirectBrandAliasProvider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/*
 * This is a port of BrandPageLayoutTest with necessary changes made to get it working in layout
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class GetLayoutV3ActionBrandPageTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<FaireDirectBrandAliasProvider>().to<TestFaireDirectBrandAliasProvider>()
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var testScenarioFactory: BrandPageTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var faireDirectBrandAliasProvider: TestFaireDirectBrandAliasProvider

    @Inject
    private lateinit var similarBrandsTestHelper: SimilarBrandsTestHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandPageBrand: BrandEvent
    private lateinit var inactiveBrand: BrandEvent
    private lateinit var defaultRetailerUser: RetailerUserTester
    private lateinit var usaRetailerUser: RetailerUserTester
    private lateinit var anonymousUser: AnonymousUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(IMMERSIVE_BRAND_TILE_BYML_XP_261124, false)
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandPageBrand = testScenario.brandPageBrand
        inactiveBrand = testScenario.inactiveBrand
        defaultRetailerUser = retailerUserTesterFactory.create()
        usaRetailerUser = retailerUserTesterFactory.create(country = Country.USA)
        anonymousUser = anonymousUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `test anonymous`() {
        val response = anonymousUser.getBrandPage(brandToken = brandPageBrand.token.id)
        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `test retailer`() {
        val response = defaultRetailerUser.getBrandPage(brandToken = brandPageBrand.token)
        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `when a negative number is given to brandPage minimumSimilarBrands, then it is a bad request`() {
        assertThatThrownBy {
            defaultRetailerUser.getBrandPage(brandToken = brandPageBrand.token, minimumSimilarBrands = -1)
        }.isBadRequest("minimumSimilarBrands need to be non-negative or not specified")

        assertThatCode {
            defaultRetailerUser.getBrandPage(brandToken = brandPageBrand.token, minimumSimilarBrands = 0)
        }.doesNotThrowAnyException()

        assertThatCode {
            defaultRetailerUser.getBrandPage(brandToken = brandPageBrand.token, minimumSimilarBrands = 1)
        }.doesNotThrowAnyException()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `layout elements have junk tokens for iOS`() {
        actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            val otherBrands = (1..5).map { similarBrandsTestHelper.buildBrand() }
            searchServiceClient.addRecommendedBrands(otherBrands.map { it.token })

            assertThat(defaultRetailerUser.getBrandPage(brandToken = brandPageBrand.token).layoutElements.single().token)
                .isEqualTo("le_0")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `similar brand tiles have rating populated`() {
        settingsMutator.writeSingleValue(CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2)

        // Setup similarity
        val targetBrand = brandPageBrand
        val similarBrands = (0..8).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        // Submit reviews
        val brandsToNumReviews = mapOf(similarBrands.first() to 2, similarBrands.last() to 1)
        for ((brand, numReviews) in brandsToNumReviews) {
            testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = numReviews.toLong(), overallRating = 4f)
        }

        // Check that the brand with 2 reviews has the rating populated while all others do not
        with(
            defaultRetailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
                .single { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") },
        ) {
            assertThat(layoutElementData.drop(1)).allSatisfy { layoutElementData ->
                assertThat(layoutElementData.brandTile?.avgBrandReviewRating).isNull()
            }
            assertThat(layoutElementData.first().brandTile?.avgBrandReviewRating).isEqualTo("4.0")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hide conditions for FD retailers with no geo restrictions`() {
        val targetBrand = brandPageBrand
        testSetupHelper.createBrandSubdomain(targetBrand.token, "paul")
        val similarBrands = (0..5).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        faireDirectBrandAliasProvider.set("paul")
        val relationshipUser = retailerUserTesterFactory.create()
        faireDirectBrandAliasProvider.remove()

        assertHideConditionsForFDWhenNoGeoRestrictions(
            retailerUser = defaultRetailerUser,
            targetBrand = targetBrand,
            relationshipUser = relationshipUser,
        )

        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_BRAND_251126, false)
        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126, false)

        assertHideConditionsForFDWhenNoGeoRestrictions(
            retailerUser = defaultRetailerUser,
            targetBrand = targetBrand,
            relationshipUser = relationshipUser,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hide conditions for FD retailers with geo restrictions`() {
        val targetBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandSubdomain(targetBrand.token, "paul")
        serviceEventFixture.updateBrand(targetBrand.token) { brand ->
            brand.copy(
                restrictedGeoConstraints = listOf(
                    GeoConstraint(country = Country.USA.iso3166alpha3),
                ),
            )
        }
        val similarBrands = (0..5).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        val retailerUser = retailerUserTesterFactory.create()
        val response1 = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response1).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }

        // valid faire direct link
        faireDirectBrandAliasProvider.set("paul")
        val response2 = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response2).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
        faireDirectBrandAliasProvider.remove()

        // with setting on, relationships that don't originate from subdomain should see the carousel if there's no
        // FD benefit
        faireDirectBrandAliasProvider.set("paul")
        val relationshipUser = retailerUserTesterFactory.create()
        faireDirectBrandAliasProvider.remove()

        val response3 = relationshipUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response3).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `don't show BYML if FD retailer has active FD discount when no geo restrictions`() {
        val targetBrand = brandPageBrand
        testSetupHelper.createBrandSubdomain(targetBrand.token, "paul")
        val similarBrands = (0..5).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        testSetupHelper.createBrandRelationship(
            retailerToken = defaultRetailerUser.token,
            brandToken = targetBrand.token,
            reason = BrandRelationship.Reason.ELEVATE,
        )
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = defaultRetailerUser.token,
            brandToken = targetBrand.token,
            amount = moneyOf(2_00, "CAD"),
            expiresAt = DateTime("2022-07-04"),
        )

        val response = defaultRetailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response).isEmpty()

        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_BRAND_251126, false)
        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126, false)

        val response2 = defaultRetailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response2).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `show BYML if FD retailer has active FD discount when geo restrictions`() {
        val targetBrand = testSetupHelper.createBrand()
        testSetupHelper.createBrandSubdomain(targetBrand.token, "paul")
        serviceEventFixture.updateBrand(targetBrand.token) { brand ->
            brand.copy(
                restrictedGeoConstraints = listOf(
                    GeoConstraint(country = Country.USA.iso3166alpha3),
                ),
            )
        }
        val similarBrands = (0..5).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createBrandRelationship(
            retailerToken = retailerUser.token,
            brandToken = targetBrand.token,
            reason = BrandRelationship.Reason.ELEVATE,
        )
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerUser.token,
            brandToken = targetBrand.token,
            amount = moneyOf(2_00, "CAD"),
            expiresAt = DateTime("2022-07-04"),
        )

        val response = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel element data size can be restricted with request`() {
        val retailerUser = usaRetailerUser
        val targetBrand = brandPageBrand
        val similarBrands = (0..24).map { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        val nonRestrictedLayoutElements = retailerUser.getBrandPage(brandToken = targetBrand.token)
            .layoutElements
            .single { it.onClickEventName == "web_brand_screen_similar_brands_carousel" }
            .layoutElementData
        assertThat(nonRestrictedLayoutElements).hasSize(20)

        val restrictedLayoutElements = retailerUser.getBrandPage(
            brandToken = targetBrand.token,
            layoutElementsDataLimit = 10,
        )
            .layoutElements
            .single { it.onClickEventName == "web_brand_screen_similar_brands_carousel" }
            .layoutElementData
        assertThat(restrictedLayoutElements).hasSize(10)

        val settingsLayoutElementsDataLimit = 10
        settingsMutator.writeSingleValue(
            setting = LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420,
            value = settingsLayoutElementsDataLimit,
        )

        val restrictedBySettingsLayoutElements = retailerUser.getBrandPage(
            brandToken = targetBrand.token,
            layoutElementsDataLimit = 15,
        )
            .layoutElements
            .single { it.onClickEventName == "web_brand_screen_similar_brands_carousel" }
            .layoutElementData
        assertThat(restrictedBySettingsLayoutElements).hasSize(settingsLayoutElementsDataLimit)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `layout API does not error if search RPC fails`() {
        val retailerUser = defaultRetailerUser
        val targetBrandToken = brandPageBrand.token

        val similarBrands = List(5) { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        assertThat(retailerUser.getBrandPage(brandToken = targetBrandToken).layoutElements.single().onClickEventName)
            .isEqualTo("web_brand_screen_similar_brands_carousel")

        searchServiceClient.setServiceUnavailableForNextRequest()
        searchServiceClient.setServiceUnavailableForNextRequest()

        assertThat(retailerUser.getBrandPage(brandToken = targetBrandToken).layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand token is required for layout elements`() {
        assertThatThrownBy {
            defaultRetailerUser.getBrandPage(brandToken = null)
        }.isBadRequest()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand token is required for sdui components`() {
        assertThatThrownBy {
            defaultRetailerUser.getBrandPageSDUIComponents(brandToken = null)
        }.isBadRequest("brandToken is required")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can specify which carousels to return in request`() {
        val retailerUser = defaultRetailerUser
        val brandToken = brandPageBrand.token

        testSetupHelper.createAndSampleProducts(brandToken, retailerUser.token)
        val similarBrandIds = similarBrandsTestHelper.buildExpectedBrandsOnDynamo(brandToken)
        searchServiceClient.addRecommendedBrands(similarBrandIds.filterNotNull().map { it.toToken<BRAND>() })

        fun getBrandPageComponentNames(carouselsToReturn: CarouselsToReturn?): List<String> {
            return retailerUser.getBrandPageSDUIComponents(brandToken, minimumSimilarBrands = 0, carouselsToReturn = carouselsToReturn)
                .componentNames()
        }

        assertThat(getBrandPageComponentNames(null))
            .containsExactly("web_brand_screen_similar_brands_carousel") // Default to BOTTOM_CAROUSELS

        assertThat(getBrandPageComponentNames(CarouselsToReturn.ALL_CAROUSELS))
            .containsExactly("brand_page_buy_from_samples", "web_brand_screen_similar_brands_carousel")

        assertThat(getBrandPageComponentNames(CarouselsToReturn.NOT_BOTTOM_CAROUSELS))
            .containsExactly("brand_page_buy_from_samples")

        assertThat(getBrandPageComponentNames(CarouselsToReturn.BOTTOM_CAROUSELS))
            .containsExactly("web_brand_screen_similar_brands_carousel")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `both SDUI and non-SDUI brand page endpoints serve requested carousels`() {
        val retailerUser = defaultRetailerUser
        val brandToken = brandPageBrand.token

        testSetupHelper.createAndSampleProducts(brandToken, retailerUser.token)
        val similarBrandIds = similarBrandsTestHelper.buildExpectedBrandsOnDynamo(brandToken)
        searchServiceClient.addRecommendedBrands(similarBrandIds.filterNotNull().map { it.toToken<BRAND>() })

        fun getSduiBrandPageCarouselName(carouselsToReturn: CarouselsToReturn): String? {
            return retailerUser.getBrandPageSDUIComponents(
                brandToken = brandToken,
                minimumSimilarBrands = 0,
                carouselsToReturn = carouselsToReturn,
            ).componentNames().singleOrNull()
        }

        fun getNonSduiBrandPageCarouselName(carouselsToReturn: CarouselsToReturn): String? {
            return retailerUser.getBrandPage(
                brandToken = brandToken,
                minimumSimilarBrands = 0,
                carouselsToReturn = carouselsToReturn,
            ).layoutElements.singleOrNull()?.onClickEventName
        }

        assertThat(getSduiBrandPageCarouselName(CarouselsToReturn.NOT_BOTTOM_CAROUSELS)).isEqualTo("brand_page_buy_from_samples")
        assertThat(getNonSduiBrandPageCarouselName(CarouselsToReturn.NOT_BOTTOM_CAROUSELS)).isEqualTo("brand_page_buy_from_samples")

        assertThat(getSduiBrandPageCarouselName(CarouselsToReturn.BOTTOM_CAROUSELS)).isEqualTo("web_brand_screen_similar_brands_carousel")
        assertThat(getNonSduiBrandPageCarouselName(CarouselsToReturn.BOTTOM_CAROUSELS)).isEqualTo("web_brand_screen_similar_brands_carousel")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws not found when the requested brand does not exist`() {
        val brandToken = Token.generate<BRAND>()
        assertThatThrownBy { defaultRetailerUser.getBrandPage(brandToken) }.isNotFound()
        assertThatThrownBy { defaultRetailerUser.getBrandPageSDUIComponents(brandToken) }.isNotFound()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws not found when the requested brand is not active`() {
        assertThatThrownBy { defaultRetailerUser.getBrandPage(inactiveBrand.token) }.isNotFound()
        assertThatThrownBy { defaultRetailerUser.getBrandPageSDUIComponents(inactiveBrand.token) }.isNotFound()
    }

    private data class BrandPageTestScenario(
        val brandPageBrand: BrandEvent,
        val inactiveBrand: BrandEvent,
    ) : TestScenario {
        @Singleton
        class Factory @Inject private constructor(
            private val categoriesTestScenarioFactory: CategoriesTestScenario.Factory,
            private val testSetupHelper: TestSetupHelper,
        ) : TestScenarioFactory<BrandPageTestScenario>() {
            override fun create(): BrandPageTestScenario {
                composeWith(categoriesTestScenarioFactory)
                return BrandPageTestScenario(
                    brandPageBrand = testSetupHelper.createBrand(),
                    inactiveBrand = testSetupHelper.createBrand(active = false),
                )
            }
        }
    }

    private fun assertHideConditionsForFDWhenNoGeoRestrictions(
        retailerUser: RetailerUserTester,
        targetBrand: BrandEvent,
        relationshipUser: RetailerUserTester,
    ) {
        val response1 = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response1).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }

        // invalid faire direct link
        faireDirectBrandAliasProvider.set("unpaul")
        val response2 = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response2).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
        faireDirectBrandAliasProvider.remove()

        // valid faire direct link
        faireDirectBrandAliasProvider.set("paul")
        val response3 = retailerUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response3).isEmpty()
        faireDirectBrandAliasProvider.remove()

        // with setting on, relationships that don't originate from subdomain should see the carousel if there's no
        // FD benefit
        val response4 = relationshipUser.getBrandPage(brandToken = targetBrand.token).layoutElements
        assertThat(response4).anyMatch { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
    }
}

private fun ViewLayout.componentNames(): List<String> {
    return renderedComponents().map { it.loggingData!!.componentName!! }
}
