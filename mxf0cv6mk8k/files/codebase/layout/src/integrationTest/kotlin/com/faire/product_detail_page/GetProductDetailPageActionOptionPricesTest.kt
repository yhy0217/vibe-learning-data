package com.faire.product_detail_page

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GetLayoutV3Action
import com.faire.layout.services.GetProductDetailPageRequest
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.misk.testers.BaseUserTester
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BACKEND_CALLER_IDENTITY = "backend-web.backend.serviceaccount.identity.linkerd.cluster.local"
private val CASE_MEASUREMENTS = Measurements(
    massUnit = MassUnit.KILOGRAMS,
    weight = 2.5,
    distanceUnit = DistanceUnit.CENTIMETERS,
    length = 40.0,
    width = 30.0,
    height = 20.0,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class GetProductDetailPageActionOptionPricesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken = brandToken).token
    }

    @Test
    fun `a retailer gets no per-country price list but keeps option wholesale and max option prices`() {
        val response = retailerUserTesterFactory.create().getProductDetailPage(productToken)

        with(response.product!!.options.values.single()) {
            assertThat(prices).isEmpty()
            assertThat(wholesalePrice).isNotNull()
        }
        assertThat(response.product!!.purchaseInformation!!.maxOptionWholesalePrice).isNotNull()
    }

    @Test
    fun `a logged-out session gets no option prices`() {
        val response = anonymousUserTesterFactory.create().getProductDetailPage(productToken)

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `a user of the product's brand keeps option prices`() {
        val response = brandUserTesterFactory.create(brandToken).getProductDetailPage(productToken)

        assertThat(optionPrices(response)).isNotEmpty()
    }

    @Test
    fun `a user of another brand cannot read the page`() {
        val otherBrandUser = brandUserTesterFactory.create(testSetupHelper.createBrand().token)

        assertThatThrownBy { otherBrandUser.getProductDetailPage(productToken) }.isNotFound()
    }

    @Test
    fun `an employee keeps option prices`() {
        val response = retailerUserTesterFactory.create(isEmployee = true).getProductDetailPage(productToken)

        assertThat(optionPrices(response)).isNotEmpty()
    }

    @Test
    fun `the backend caller rpc gives a retailer no per-country price list`() {
        val response = getProductDetailPageRpc(retailerUserTesterFactory.create())

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `the backend caller rpc keeps option prices for a user of the product's brand`() {
        val response = getProductDetailPageRpc(brandUserTesterFactory.create(brandToken))

        assertThat(optionPrices(response)).isNotEmpty()
    }

    @Test
    fun `the backend caller rpc hides case measurements from a retailer and keeps them for a user of the brand`() {
        val caseProductToken = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            createProductOption = false,
        ).token
        val option = testSetupHelper.createProductOption(productToken = caseProductToken, brandToken = brandToken)
        testSetupHelper.updateProductOption(option.token) { event ->
            event.copy(version = event.version + 1, caseMeasurements = CASE_MEASUREMENTS)
        }

        val retailerResponse = getProductDetailPageRpc(retailerUserTesterFactory.create(), caseProductToken)
        val brandResponse = getProductDetailPageRpc(brandUserTesterFactory.create(brandToken), caseProductToken)

        assertThat(retailerResponse.product!!.options.values.single().caseMeasurements).isNull()
        assertThat(brandResponse.product!!.options.values.single().caseMeasurements).isEqualTo(CASE_MEASUREMENTS)
    }

    private fun getProductDetailPageRpc(
        userTester: BaseUserTester,
        requestedProductToken: Token<PRODUCT> = productToken,
    ): ProductPageResponse {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(InternalServicesUtils.SERVICE_HEADER to BACKEND_CALLER_IDENTITY),
        ) {
            userTester.action<GetLayoutV3Action>()
                .GetProductDetailPage(GetProductDetailPageRequest(productToken = requestedProductToken.id))
        }
    }

    private fun optionPrices(response: ProductPageResponse): List<ProductOption.Price> {
        return response.product!!.options.values.single().prices
    }
}
