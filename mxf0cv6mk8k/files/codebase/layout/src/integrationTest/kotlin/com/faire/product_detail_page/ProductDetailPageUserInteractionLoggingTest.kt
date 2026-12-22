package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductDetailPageUserInteractionLoggingTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var userInteractionLogger: UserInteractionLogger

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
        retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token
    }

    @Test
    fun `records product page interaction for mobile clients`() {
        assertThat(getProductPageInteractions()).isEmpty()

        actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getProductDetailPage(productToken)
        }

        assertThat(getProductPageInteractions()).containsExactly(productToken)
    }

    @Test
    fun `does not record product page interaction for web clients`() {
        assertThat(getProductPageInteractions()).isEmpty()

        retailerUser.getProductDetailPage(productToken)

        assertThat(getProductPageInteractions()).isEmpty()
    }

    @Test
    fun `does not record product page interaction on a mobile shadow read`() {
        assertThat(getProductPageInteractions()).isEmpty()

        actionScopedRequestInformationProvider.asMobileClient(
            headers = mapOf(RequestInformation.PERF_DARK_READ_HEADER to "true"),
        ) {
            retailerUser.getProductDetailPage(productToken)
        }

        assertThat(getProductPageInteractions()).isEmpty()
    }

    private fun getProductPageInteractions(): List<Token<PRODUCT>> {
        return retailerUser.inSession {
            userInteractionLogger.getUserInteractions().productPageInteractions.mapNotNull { it.productToken?.toToken() }
        }
    }
}
