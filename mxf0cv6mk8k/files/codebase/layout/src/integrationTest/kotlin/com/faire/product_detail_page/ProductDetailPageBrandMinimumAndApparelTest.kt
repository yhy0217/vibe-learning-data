package com.faire.product_detail_page

import com.faire.address.Country.CAN
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.money.MoneyChanger
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductDetailPageBrandMinimumAndApparelTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `serves the retailer's brand minimum order amount and the brand's apparel flag`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 150_00, reorderMinimumAmountCents = 75_00)
        testSetupHelper.setBrandAudience(brandToken = brand.token, isApparel = true)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val response = retailerUser.getProductDetailPage(product.token)

        with(response.brand!!) {
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(150_00, USD))
            assertThat(isApparel).isTrue()
        }
    }

    @Test
    fun `serves a non-US retailer the brand's USA minimum converted to their currency`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 150_00)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val canadianRetailerUser = retailerUserTesterFactory.create(country = CAN, state = null, currency = CAD)

        val response = canadianRetailerUser.getProductDetailPage(product.token)

        assertThat(response.brand!!.minimumOrderAmount).isEqualTo(moneyChanger.convert(moneyOf(150_00, USD), CAD))
    }

    @Test
    fun `records the Faire Source retailer experiment assignment on a direct request`() {
        val product = createProductForBrand(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        enrollRetailersInFaireSourceExperiment()

        retailerUser.getProductDetailPage(product)

        settingAssignmentRecorder.assertAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, retailerUser.token)
    }

    @Test
    fun `reads the Faire Source retailer experiment without recording an assignment on a shadow read`() {
        val product = createProductForBrand(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        enrollRetailersInFaireSourceExperiment()

        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(RequestInformation.PERF_DARK_READ_HEADER to "true"),
        ) {
            retailerUser.getProductDetailPage(product)
        }

        assertThat(response.brand!!.minimumOrderAmount).isNull()
        settingAssignmentRecorder.assertNoAssignments(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
    }

    private fun createProductForBrand(fulfilledByFaireStatus: FulfilledByFaireStatusType): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand(fulfilledByFaireStatus = fulfilledByFaireStatus)
        return testSetupHelper.createProductForBrand(brandToken = brand.token).token
    }

    private fun enrollRetailersInFaireSourceExperiment() {
        settingsMutator.writeConfiguration(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = ZERO_PERCENT
                    value = false
                }
                treatment("treatment") {
                    ratio = ONE_HUNDRED_PERCENT
                    value = true
                }
            }
        }
        settingAssignmentRecorder.reset()
    }
}
