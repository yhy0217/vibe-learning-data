package com.faire.layout.product_page

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandFilter
import com.faire.proto.data.BrandFilterPurpose
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.SearchFaireSourceProductsResponse
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MAX_FAIRE_SOURCE_RESULTS = 36

/**
 * End-to-end wiring tests for the Faire Source mini shop on the product page. Focused on the
 * pieces that only the full SDUI pipeline can verify — the settings-driven retailer eligibility
 * gate in [com.faire.fbf.FaireFulfillmentEligibilityChecker] and the SDUI-request routing.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    private lateinit var retailer: RetailerUserTester
    private lateinit var fbfBrandToken: Token<TokenType.BRAND>
    private lateinit var sourceProduct: ProductEvent
    private lateinit var topFaireSourceProductTokens: List<Token<TokenType.PRODUCT>>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        val fbfBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        fbfBrandToken = fbfBrand.token

        val secondFbfToken = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        ).token

        sourceProduct = testSetupHelper.createProductForBrand(
            brandToken = fbfBrandToken,
        )

        membershipUtils.enrollInInsider(retailer.token, MembershipEligibility.NAM_V4_LOW)

        topFaireSourceProductTokens = List(10) {
            testSetupHelper.createProductForBrand(brandToken = secondFbfToken).token
        }
        stubFaireSourceRecommendations(retailer.token)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `faire source components appear for Faire Source eligible retailer`() {
        val faireSourceEligibleRetailer = retailerUserTesterFactory.create()
        stubFaireSourceRecommendations(faireSourceEligibleRetailer.token)

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = faireSourceEligibleRetailer.getProductPageSDUIComponents(productToken = sourceProduct.token)
            val components = response.getComponents()

            assertThat(components).anyMatch { component ->
                component.loggingData?.componentName?.contains("faire_source_mini_shop_header") == true ||
                    component.loggingData?.componentName?.contains("faire_source_mini_shop_grid") == true
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `faire source components do not appear for retailer when Faire Source experience is off`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        val nonFaireSourceRetailer = retailerUserTesterFactory.create()
        stubFaireSourceRecommendations(nonFaireSourceRetailer.token)

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = nonFaireSourceRetailer.getProductPageSDUIComponents(productToken = sourceProduct.token)
            val components = response.getComponents()

            assertThat(components).noneMatch { component ->
                component.loggingData?.componentName?.contains("faire_source_mini_shop_header") == true ||
                    component.loggingData?.componentName?.contains("faire_source_mini_shop_grid") == true
            }
        }
    }

    private fun stubFaireSourceRecommendations(retailerToken: Token<RETAILER>) {
        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
                anchorProductTokens = listOf(sourceProduct.token.id),
                maxNumResults = MAX_FAIRE_SOURCE_RESULTS,
                brandFilter = BrandFilter(
                    brandToken = fbfBrandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = topFaireSourceProductTokens.map { RpcProduct(token = it.id) },
            ),
        )
    }
}
