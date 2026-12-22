package com.faire.layout.actions

import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.app.AppHeaders
import com.faire.category.NavigationTreeTestFixtures
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.proto.data.NavigationTreeNode.NodeContentType
import com.faire.proto.data.SearchPageResultType
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD
import com.faire.settings.SettingsMutator
import com.faire.settings.overrideOutOfFaireSourceExperience
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchBrandResultsTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, false)
    }

    @Test
    fun `settingToAssignOnGridView are propagated to brand products component onView`() {
        val brands = List(3) { testSetupHelper.createBrand(initialProductCount = 0) }

        val mainProduct1 = testQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[0].token).token,
        )
        val mainProduct2 = testQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[1].token).token,
        )
        val brandProduct1 = testQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[2].token).token,
        )
        val brandProduct2 = testQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[2].token).token,
        )

        val mainProducts = listOf(mainProduct1, mainProduct2)
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { it.impressionId!! },
            brandSearchProducts = listOf(brandProduct1, brandProduct2),
        )
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        // first brand product gets settings since its shown above the grid
        assertThat(
            response.brandProductComponents().first().onView.mapNotNull { it.assignSetting?.settingName },
        ).contains("SETTING_1", "SETTING_2")
        assertThat(
            response.brandProductComponents().drop(1)
                .flatMap { component -> component.onView.mapNotNull { it.assignSetting?.settingName } },
        ).doesNotContain("SETTING_1", "SETTING_2")
        assertThat(
            response.mainGridProductComponents()
                .flatMap { component -> component.onView.mapNotNull { it.assignSetting?.settingName } },
        ).doesNotContain("SETTING_1", "SETTING_2")
    }

    @Test
    fun `settingToAssignOnGridView are propagated to no results component onView`() {
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))
        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )
        assertThat(response.layoutComponents!!.components.last().onView.mapNotNull { it.assignSetting?.settingName })
            .contains("SETTING_1", "SETTING_2")
    }

    @Test
    fun `returns faire source label when brand and retailer have fbf benefits (Mobile)`() {
        settingsMutator.overrideOutOfFaireSourceExperience(retailerUser.token)

        // setup category recommendation link header component data
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NodeContentType.PRODUCT,
            pathIdentifier = "test",
            displayName = "Test Hub",
            urlId = "test",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
        )

        val fbfBenefitsRetailerUser = retailerUserTesterFactory.create()
        testSetupHelper.updateRetailer(fbfBenefitsRetailerUser.token) { event ->
            event.copy(latestMembership = Membership(state = Membership.State.ACTIVE))
        }

        val fbfBenefitsBrand = testSetupHelper.createBrand(
            name = "FBF Benefits Brand",
            initialProductCount = 0,
            isCurrentlyTopShop = true,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = fbfBenefitsRetailerUser.token,
            brandToken = fbfBenefitsBrand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_STATE,
        )
        val fbfBenefitsBrandProducts = List(2) { testSetupHelper.createProductForBrand(fbfBenefitsBrand.token) }
        val nonFbfBenefitsBrand = testSetupHelper.createBrand(
            name = "Non FBF Benefits Brand",
            initialProductCount = 0,
            isCurrentlyTopShop = true,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
        )
        val nonFbfBenefitsBrandProducts = List(2) { testSetupHelper.createProductForBrand(nonFbfBenefitsBrand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "fbf benefits brand search",
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = fbfBenefitsBrand.token,
            brandSearchProducts = fbfBenefitsBrandProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        searchServiceClient.overrideProductsForQuery(
            query = "non fbf benefits brand search",
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = nonFbfBenefitsBrand.token,
            brandSearchProducts = nonFbfBenefitsBrandProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val fbfRetailerFbfBrandFaireSourceLabel = fbfBenefitsRetailerUser.getSearchPageSDUIFilteredComponents(
                query = "fbf benefits brand search",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            ).aboveFilterBarLayoutComponents!!.components
                .single { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
                .brandInformationComponent?.faireSourceLabel
            assertThat(fbfRetailerFbfBrandFaireSourceLabel!!.type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BADGE)

            val nonFbfRetailerFbfBrandFaireSourceLabel = retailerUser.getSearchPageSDUIFilteredComponents(
                query = "fbf benefits brand search",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            ).aboveFilterBarLayoutComponents!!.components
                .single { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
                .brandInformationComponent!!.faireSourceLabel
            assertThat(nonFbfRetailerFbfBrandFaireSourceLabel).isNull()

            val fbfRetailerNonFbfBrandFaireSourceLabel = fbfBenefitsRetailerUser.getSearchPageSDUIFilteredComponents(
                query = "non fbf benefits brand search",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            ).aboveFilterBarLayoutComponents!!.components
                .single { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
                .brandInformationComponent!!.faireSourceLabel
            assertThat(fbfRetailerNonFbfBrandFaireSourceLabel).isNull()

            val nonFbfRetailerNonFbfBrandFaireSourceLabel = retailerUser.getSearchPageSDUIFilteredComponents(
                query = "non fbf benefits brand search",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            ).aboveFilterBarLayoutComponents!!.components
                .single { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
                .brandInformationComponent!!.faireSourceLabel
            assertThat(nonFbfRetailerNonFbfBrandFaireSourceLabel).isNull()
        }
    }

    @Test
    fun `returns the shared minimum for Faire Source brands when retailer and brand have FBF Benefits (Mobile)`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(75_00L, CurrencyUnit.USD))

        val (fbfRetailerBrandMinimum, nonFbfRetailerBrandMinimum) = getBrandHeaderMinimumsForFbfAndNonFbfRetailers()

        assertThat(fbfRetailerBrandMinimum).isEqualToUSD(75_00L)
        assertThat(nonFbfRetailerBrandMinimum).isEqualToUSD(100_00L)
    }

    @Test
    fun `does not return brand minimum for Faire Source brands when retailer and brand have FBF Benefits (Mobile)`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, false)

        val (fbfRetailerBrandMinimum, nonFbfRetailerBrandMinimum) = getBrandHeaderMinimumsForFbfAndNonFbfRetailers()

        assertThat(fbfRetailerBrandMinimum).isNull()
        assertThat(nonFbfRetailerBrandMinimum).isEqualToUSD(100_00L)
    }

    @Test
    fun `search page sdui endpoint returns products when product results are requested`() {
        val brand = testSetupHelper.createBrand()
        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val productTypeResults = listOf(
            SearchPageResultType.PRODUCT_RESULTS,
            null, // default to product results
        )

        for (resultType in productTypeResults) {
            val response = retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                pageNumber = 1,
                resultType = resultType,
            )
            // Verify product is returned in the results
            assertThat(
                response.layoutComponents!!.components.mapNotNull {
                    it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
                },
            ).containsExactly(productToken.id)
        }
    }

    private fun getBrandHeaderMinimumsForFbfAndNonFbfRetailers(): BrandHeaderMinimums {
        settingsMutator.overrideOutOfFaireSourceExperience(retailerUser.token)

        // setup category recommendation link header component data
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NodeContentType.PRODUCT,
            pathIdentifier = "test",
            displayName = "Test Hub",
            urlId = "test",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
        )

        val fbfBenefitsRetailerUser = retailerUserTesterFactory.create()
        testSetupHelper.updateRetailer(fbfBenefitsRetailerUser.token) { event ->
            event.copy(latestMembership = Membership(state = Membership.State.ACTIVE))
        }

        val fbfBenefitsBrand = testSetupHelper.createBrand(
            name = "FBF Benefits Brand",
            initialProductCount = 0,
            isCurrentlyTopShop = true,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            minimums = listOf(
                Brand.Minimum(
                    retailerRegion = USA_RETAILER_REGION,
                    firstOrderMinimum = moneyOf(100_00L, CurrencyUnit.USD),
                    minimumOrderAmount = moneyOf(100_00L, CurrencyUnit.USD),
                    reorderMinimum = moneyOf(100_00L, CurrencyUnit.USD),
                ),
            ),
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = fbfBenefitsRetailerUser.token,
            brandToken = fbfBenefitsBrand.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_STATE,
        )
        val fbfBenefitsBrandProducts = List(2) { testSetupHelper.createProductForBrand(fbfBenefitsBrand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = fbfBenefitsBrand.token,
            brandSearchProducts = fbfBenefitsBrandProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val fbfRetailerResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            fbfBenefitsRetailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            )
        }

        val nonFbfRetailerResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                pageNumber = 1,
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            )
        }

        val fbfRetailerBrandMinimum = fbfRetailerResponse.aboveFilterBarLayoutComponents!!
            .components
            .first { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
            .brandInformationComponent!!
            .brandMinimum

        val nonFbfRetailerBrandMinimum = nonFbfRetailerResponse.aboveFilterBarLayoutComponents!!
            .components
            .first { it.loggingData?.componentName == SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT }
            .brandInformationComponent!!
            .brandMinimum

        return BrandHeaderMinimums(
            fbfRetailer = fbfRetailerBrandMinimum,
            nonFbfRetailer = nonFbfRetailerBrandMinimum,
        )
    }

    private fun testQueryProduct(
        token: com.faire.common.Token<com.faire.common.TokenType.PRODUCT>,
        impressionId: String = impressionsRecorder.generateImpressionId(),
        promotedBy: List<com.faire.proto.data.Product.PromotedType>? = listOf(),
    ): TestQueryProduct {
        return TestQueryProduct(token, impressionId, promotedBy)
    }
}

private data class BrandHeaderMinimums(
    val fbfRetailer: FaireMoney?,
    val nonFbfRetailer: FaireMoney?,
)
