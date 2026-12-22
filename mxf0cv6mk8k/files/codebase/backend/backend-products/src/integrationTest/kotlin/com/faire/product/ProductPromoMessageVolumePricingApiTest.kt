package com.faire.product

import com.faire.address.AddressFixtures
import com.faire.brand.onboarding.TestBrandOnboardingModule
import com.faire.brand_orders.retailer.BackendOrdersRetailerWorkerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.brand_orders.placeOrder
import com.faire.pdp.BackendProductPageModule
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.retailers.CoreRetailerSetting.FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020
import com.faire.retailers.admin.setTermsLimits
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        TestBrandOnboardingModule::class,
        BackendOrdersRetailerWorkerModule::class,
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
    ],
)
internal class ProductPromoMessageVolumePricingApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var product: Product
    private val adminUser: AdminUserTester by lazy { adminUserTesterFactory.getOrCreateDefault() }

    @Before
    @RunJobs
    fun setUp() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        brand = brandBuilderProvider.get().build()
        retailerUser = retailerUserTesterFactory.signUp()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        // start the clock up mid year 2023
        clock.setNow(DateTime(2023, 7, 23, 10, 0))
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        product = productBuilderProvider.get().build(brand)
        retailerUser = retailerUserTesterFactory.create {
            setRetailerAddress(AddressFixtures.USA_ADDRESS_NEW_YORK)
        }

        // Since some tests deal with large amounts we have to set this limit high
        adminUser.setTermsLimits(retailerUser.retailerToken, 90_000_00L)
    }

    @RunJobs
    @Test
    fun `if no condition matches, show no message`() {
        assertThat(retailerUser.getRetailerPdpResponseByToken(product.token!!).product!!.messages!!.infoTexts).isEqualTo(
            listOf(
                InformationMessage(
                    type = InformationMessage.Type.SHIPS_FROM,
                    style = InformationMessage.Style.REGULAR,
                    text = "Ships from United States",
                    textColor = "333333",
                    position = InformationMessage.Position.BOTTOM,
                    iconUrl = "https://cdn.faire.com/fastly/f604d38a8a6a007e25c92194dc06396f6810e47815f588f1a16592ef4f7d1e7f.png",
                ),
                InformationMessage(
                    iconUrl = "https://cdn.faire.com/fastly/79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png",
                    type = InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER,
                    style = InformationMessage.Style.REGULAR,
                    text = "Eligible for <b>free returns</b>",
                    tooltip = "We offer free returns on every first order with a new brand.",
                    textColor = "333333",
                    position = InformationMessage.Position.BOTTOM,
                ),
            ),
        )
    }

    @RunJobs
    @Test
    fun `volume pricing promo`() {
        retailerUser.placeOrder(product, 50L)
        val promoMessage = retailerUser.getProductPromoMessages(product.token!!).promoMessages.single()
        assertThat(promoMessage.type).isEqualTo(InformationMessage.Type.VOLUME_PRICING)
        assertThat(promoMessage.text).isEqualTo("3% off with volume pricing")
        assertThat(promoMessage.textColor).isEqualTo("333333")
        assertThat(promoMessage.icon?.type).isEqualTo(FaireIcon.Type.VOLUME_BASED_DISCOUNT)
    }

    @RunJobs
    @Test
    fun `volume pricing promo doesn't show when setting is off`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207, false)
        retailerUser.placeOrder(product, 50L)
        assertThat(retailerUser.getProductPromoMessages(product.token!!).promoMessages).isEmpty()
    }

    @RunJobs
    @Test
    fun `volume pricing promo doesn't show when disabled`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, true)
        retailerUser.placeOrder(product, 50L)
        assertThat(retailerUser.getProductPromoMessages(product.token!!).promoMessages).isEmpty()
    }
}
