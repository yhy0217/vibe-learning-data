package com.faire.product

import com.faire.address.AddressFixtures
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.insider.benefit.InsiderBrandCoverageTestUtils
import com.faire.insider.membership.MembershipTestUtils
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325
import com.faire.settings.SettingsMutator
import com.faire.settings.overrideOutOfFaireSourceExperience
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val FAIRE_SOURCE_ICON_URL =
    "https://cdn.faire.com/fastly/004cfec09f9d6c6f5659bc5ce62824e72c6c0cd076606fc62e0ca976d3fdfd3a.png"

@TagProductArea(ProductArea.FAIRE_SOURCE)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductPromoMessageApiFaireSourceTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var testScenarioFactory: ProductPromoMessageApiFaireSourceTestScenario.Factory

    @Inject
    private lateinit var insiderBrandCoverageUtils: InsiderBrandCoverageTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var fbfRetailer: RetailerUserTester
    private lateinit var nonFbfRetailer: RetailerUserTester
    private lateinit var fbfBrand: Brand
    private lateinit var nonFbfBrand: Brand

    private lateinit var fbfProduct: Product
    private lateinit var nonFbfProduct: Product

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        fbfBrand = testScenario.fbfBrand
        nonFbfBrand = testScenario.nonFbfBrand
        fbfProduct = testScenario.fbfProduct
        nonFbfProduct = testScenario.nonFbfProduct
        fbfRetailer = testScenario.fbfRetailer
        nonFbfRetailer = testScenario.nonFbfRetailer
    }

    @RunJobs
    @Test
    fun `insider upsell and faire source banner shown for insider eligible retailer`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        insiderBrandCoverageUtils.seedInsiderBrandCoverage(nonFbfRetailer, freeShippingBrands = listOf(fbfBrand))
        val promoMessages = nonFbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages
        with(promoMessages.first()) {
            assertThat(type).isEqualTo(InformationMessage.Type.INSIDER_UPSELL)
        }
        with(promoMessages.last()) {
            assertThat(title).isEqualTo("Bundle with any Faire Source brand and share the $50 minimum.")
            assertThat(type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BANNER)
            assertThat(text).isNull()
            assertThat(helpLink).isEqualTo("https://www.faire.com/faire-source/about")
            assertThat(iconUrl).isEqualTo(FAIRE_SOURCE_ICON_URL)
        }
        assertThat(promoMessages).hasSize(2)
    }

    @RunJobs
    @Test
    fun `only faire source banner shown for non insider eligible retailer`() {
        val nonEligibleRetailer = retailerUserTesterFactory.signUp()
            .setRetailerAddress(AddressFixtures.USA_ADDRESS_BOSTON)
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)

        val promoMessages = nonEligibleRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages

        with(promoMessages.first()) {
            assertThat(title).isEqualTo("Bundle with any Faire Source brand and share the $50 minimum.")
            assertThat(type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BANNER)
            assertThat(text).isNull()
        }
        assertThat(promoMessages).noneMatch { it.type == InformationMessage.Type.INSIDER_UPSELL }
        assertThat(promoMessages).hasSize(1)
    }

    @RunJobs
    @Test
    fun `faire source banner shown with bundle copy and insider description for active Insider`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        val promoMessages = fbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages
        with(promoMessages.first()) {
            assertThat(title).isEqualTo("Bundle with any Faire Source brand and share the $50 minimum.")
            assertThat(type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BANNER)
            assertThat(text).isEqualTo("Free shipping for Insiders.")
            assertThat(helpLink).isEqualTo("https://www.faire.com/faire-source/about")
            assertThat(iconUrl).isEqualTo(FAIRE_SOURCE_ICON_URL)
        }
        with(promoMessages.last()) {
            assertThat(text).isEqualTo("Free shipping")
        }
        assertThat(promoMessages).hasSize(2)
    }

    @RunJobs
    @Test
    fun `faire source banner shown with bundle framing for non-Insider as a single line`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        val promoMessages = nonFbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages
        with(promoMessages.first { it.type == InformationMessage.Type.FAIRE_SOURCE_BANNER }) {
            assertThat(title).isEqualTo("Bundle with any Faire Source brand and share the $50 minimum.")
            assertThat(text).isNull()
        }
    }

    @RunJobs
    @Test
    fun `faire source banner not shown when retailer or brand are not eligible`() {
        settingsMutator.overrideOutOfFaireSourceExperience(nonFbfRetailer.retailerToken.toToken())
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        assertThat(nonFbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages)
            .noneMatch { it.type == InformationMessage.Type.FAIRE_SOURCE_BANNER }
        assertThat(fbfRetailer.getProductPromoMessages(nonFbfProduct.token!!).promoMessages)
            .noneMatch { it.type == InformationMessage.Type.FAIRE_SOURCE_BANNER }
    }

    @RunJobs
    @Test
    fun `faire source banner not shown when conductor setting is enabled`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, true)
        val promoMessages = fbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages
        assertThat(promoMessages)
            .noneMatch { it.type == InformationMessage.Type.FAIRE_SOURCE_BANNER }
    }

    @RunJobs
    @Test
    fun `faire source banner shown when conductor setting is disabled`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325, false)
        val promoMessages = fbfRetailer.getProductPromoMessages(fbfProduct.token!!).promoMessages
        assertThat(promoMessages.first().type).isEqualTo(InformationMessage.Type.FAIRE_SOURCE_BANNER)
    }
}

private class ProductPromoMessageApiFaireSourceTestScenario(
    val fbfBrand: Brand,
    val nonFbfBrand: Brand,
    val fbfProduct: Product,
    val nonFbfProduct: Product,
    val fbfRetailer: RetailerUserTester,
    val nonFbfRetailer: RetailerUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject private constructor(
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val membershipUtils: MembershipTestUtils,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
    ) : TestScenarioFactory<ProductPromoMessageApiFaireSourceTestScenario>() {
        @RunJobs
        override fun create(): ProductPromoMessageApiFaireSourceTestScenario {
            val fbfBrand = brandBuilderProvider.get()
                .setFulfilledByFaireStatus(FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
                .build()
            val fbfProduct = productBuilderProvider.get().build(fbfBrand)
            val nonFbfBrand = brandBuilderProvider.get().build()
            val nonFbfProduct = productBuilderProvider.get().build(nonFbfBrand)
            val fbfRetailer = retailerUserTesterFactory.signUp()
                .setRetailerAddress(AddressFixtures.USA_ADDRESS_BOSTON)
            membershipUtils.linkCardAndBuyInsiderMembership(fbfRetailer)
            val nonFbfRetailer = retailerUserTesterFactory.signUp()
                .setRetailerAddress(AddressFixtures.USA_ADDRESS_BOSTON)
            membershipUtils.grantMembershipEligibility(nonFbfRetailer)
            return ProductPromoMessageApiFaireSourceTestScenario(
                fbfBrand = fbfBrand,
                nonFbfBrand = nonFbfBrand,
                fbfProduct = fbfProduct,
                nonFbfProduct = nonFbfProduct,
                fbfRetailer = fbfRetailer,
                nonFbfRetailer = nonFbfRetailer,
            )
        }
    }
}
