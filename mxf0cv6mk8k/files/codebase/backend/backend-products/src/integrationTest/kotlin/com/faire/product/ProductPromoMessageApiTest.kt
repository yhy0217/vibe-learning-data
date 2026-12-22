package com.faire.product

import com.faire.address.Country
import com.faire.brand.onboarding.TestBrandOnboardingModule
import com.faire.brand.promos.PromotionalEventTestUtils
import com.faire.brand.promos.createMarketPromoCollection
import com.faire.brand_orders.retailer.BackendOrdersRetailerWorkerModule
import com.faire.category.CategoryTestUtils
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.BRAND_PREVIEW_HEADER
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.orders.submitOrder
import com.faire.pdp.BackendProductPageModule
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.Product
import com.faire.retailers.CoreRetailerSetting.FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020
import com.faire.retailers.admin.confirmRetailerIdentity
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit.DAYS

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessageApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .extraModules(
            TestBrandOnboardingModule,
            BackendOrdersRetailerWorkerModule,
        )
        .addOverrideModules(
            BackendExclusivityAgreementModule,
        )
        .addOverrideModules(
            BackendProductPageModule,
        )
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var promotionalEventTestUtils: PromotionalEventTestUtils

    @Inject
    private lateinit var testScenarioFactory: PromoMessageTestScenario.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var nonApparelPreorderProductFromApparelBrand: Product
    private lateinit var apparelBrandTester: BrandUserTester

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020, false)
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        promotionalEventTestUtils.setupFeaturedEventPercentageDiscountMatching()
        // we need RunJobs here so that ActuallyUpdateBrandProductCountsJob runs
        retailerUser = testScenario.retailerUser
        apparelBrandTester = testScenario.apparelBrandTester
        nonApparelPreorderProductFromApparelBrand = testScenario.nonApparelPreorderProductFromApparelBrand
    }

    @RunJobs
    @Test
    fun `brand preview header shows brand users the retailer matched market promo message`() {
        val featuredPromotionalEvent = promotionalEventTestUtils.createPromotionalEvent()
        promotionalEventTestUtils.setClockToBrandPortalTime(featuredPromotionalEvent)
        apparelBrandTester.createMarketPromoCollection(
            childPromos = listOf(
                BrandPromo(
                    minimumCents = 500_00L,
                    freeShipping = true,
                    discountBps = 10_00L,
                ),
            ),
        )
        promotionalEventTestUtils.setClockToStandardShowTime(featuredPromotionalEvent)
        promotionalEventTestUtils.runBrandPromoCollectionStateUpdaterTask()

        val productToken = nonApparelPreorderProductFromApparelBrand.token!!

        fun brandUserMessages(previewHeader: String? = null): List<String?> {
            val read = {
                apparelBrandTester.getProductPromoMessages(productToken).promoMessages.map { it.text }
            }
            return if (previewHeader == null) {
                read()
            } else {
                actionScopedRequestInformationProvider.withRequestInformationOverride(
                    headers = mapOf(BRAND_PREVIEW_HEADER to previewHeader),
                ) { read() }
            }
        }

        val unmatched = brandUserMessages()
        val matched = brandUserMessages(previewHeader = "true")

        assertThat(unmatched).containsExactly("Up to 10% off + free shipping on orders US\$500+")
        assertThat(matched).containsExactly("Up to 20% off + free shipping on orders US\$500+")
        assertThat(brandUserMessages(previewHeader = "false")).isEqualTo(unmatched)

        val retailerResponse = retailerUser.getProductPromoMessages(productToken)
        assertThat(retailerResponse.promoMessages.map { it.text })
            .containsExactly("Up to 20% off + free shipping on orders \$500+")
        assertThat(retailerResponse.brandPromoModalInfo?.description).isNotBlank()
    }

    @RunJobs
    @Test
    fun `should return faire direct information promo message if applicable`() {
        val brand = brandBuilderProvider.get()
            .setName("Test Brand")
            .setBasedIn(Country.USA)
            .setTokenAlias("brand")
            .build()
        val product = productBuilderProvider.get().build(brand)
        brandUserTesterFactory.signUp(brand.token!!)

        val faireDirectRetailer = retailerUserTesterFactory.signUp(
            subdomain = brand.tokenAlias,
        )

        val expiredFaireDirectRetailer = retailerUserTesterFactory.signUp(
            subdomain = brand.tokenAlias,
        )

        checkPromoMessages(
            productToken = product.token!!,
            user = retailerUser,
        )

        checkPromoMessages(
            productToken = product.token!!,
            promoMessages = listOf(
                "50% off & 1 year of free shipping",
            ),
            user = faireDirectRetailer,
        )
        checkPdpInfoTexts(
            productToken = product.token!!,
            infoTexts = listOf(
                "Ships from United States",
                "Eligible for <b>free returns</b>",
            ),
            user = faireDirectRetailer,
        )

        checkPromoMessages(
            productToken = product.token!!,
            promoMessages = listOf(
                "50% off & 1 year of free shipping",
            ),
            user = expiredFaireDirectRetailer,
        )

        val orderTester = faireDirectRetailer.submitOrder(product)
        assertThat(orderTester.getOrder().brandOrders.first().isElevateOrder).isTrue()

        // only first order displays the "free returns" message. Day of first order (even tho they are eligible for returns)
        // does not show the message
        checkPromoMessages(
            productToken = product.token!!,
            user = faireDirectRetailer,
        )
        checkPdpInfoTexts(
            productToken = product.token!!,
            infoTexts = listOf(
                "Ships from United States",
            ),
            user = faireDirectRetailer,
        )

        clock.advance(31, DAYS)

        checkPromoMessages(
            productToken = product.token!!,
            user = expiredFaireDirectRetailer,
        )
    }

    @Test
    fun `option token from another product is ignored`() {
        val otherBrand = brandBuilderProvider.get().setName("Other Test Brand").build()
        val otherProductOptionToken = productBuilderProvider.get().build(otherBrand).options.first().token!!
        val productToken = nonApparelPreorderProductFromApparelBrand.token!!

        val response = retailerUser.getProductPromoMessages(
            productToken = productToken,
            optionToken = otherProductOptionToken,
        )

        assertThat(response).isEqualTo(retailerUser.getProductPromoMessages(productToken))
    }

    @Test
    fun `option token of the product is accepted`() {
        val productToken = nonApparelPreorderProductFromApparelBrand.token!!
        val response = retailerUser.getProductPromoMessages(
            productToken = productToken,
            optionToken = nonApparelPreorderProductFromApparelBrand.options.first().token!!,
        )

        assertThat(response.promoMessages).isEqualTo(retailerUser.getProductPromoMessages(productToken).promoMessages)
    }

    @Test
    fun `option token of another token type is ignored`() {
        val productToken = nonApparelPreorderProductFromApparelBrand.token!!

        val response = retailerUser.getProductPromoMessages(
            productToken = productToken,
            optionToken = Token.generate<PREPACK>().id,
        )

        assertThat(response).isEqualTo(retailerUser.getProductPromoMessages(productToken))
    }

    private fun checkPromoMessages(
        productToken: String,
        promoMessages: List<String> = listOf(),
        user: RetailerUserTester = retailerUser,
    ) {
        assertThat(user.getProductPromoMessages(productToken).promoMessages.map { it.text })
            .containsExactlyElementsOf(promoMessages)
    }

    private fun checkPdpInfoTexts(
        productToken: String,
        infoTexts: List<String>,
        user: RetailerUserTester = retailerUser,
    ) {
        assertThat(user.getRetailerPdpResponseByToken(productToken).product!!.messages!!.infoTexts.map { it.text })
            .containsExactlyElementsOf(infoTexts)
    }

    private data class PromoMessageTestScenario(
        val retailerUser: RetailerUserTester,
        val nonApparelPreorderProductFromApparelBrand: Product,
        val apparelBrandTester: BrandUserTester,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val retailerUserTesterFactory: RetailerUserTester.Factory,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val adminUserTesterFactory: AdminUserTester.Factory,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val categoryTestUtils: CategoryTestUtils,
        ) : TestScenarioFactory<PromoMessageTestScenario>() {

            // we need RunJobs here so that ActuallyUpdateBrandProductCountsJob runs
            override fun getRunJobConfiguration(): TestScenarioFactory.RunJobConfiguration {
                return TestScenarioFactory.RunJobConfiguration(runJobs = true)
            }

            override fun create(): PromoMessageTestScenario {
                categoryTestUtils.createCategoriesForTest()

                val retailerUser = retailerUserTesterFactory.signUp { setRetailerDefaultAddress() }
                adminUserTesterFactory.getOrCreateDefault().confirmRetailerIdentity(retailerUser.retailerToken)
                val apparelBrand = brandBuilderProvider.get()
                    .setName("Apparel Test Brand")
                    .setShipsFrom("CAN")
                    .setPrimaryCategory(APPAREL)
                    .setNumberOfStockists(5)
                    .build()

                val apparelBrandTester = brandUserTesterFactory.signUp(apparelBrand.token!!)

                val nonApparelPreorderProductFromApparelBrand = productBuilderProvider.get()
                    .makePreorderable()
                    .setTaxonomyType("Bath Caddy")
                    .build(apparelBrand)

                return PromoMessageTestScenario(
                    retailerUser = retailerUser,
                    nonApparelPreorderProductFromApparelBrand = nonApparelPreorderProductFromApparelBrand,
                    apparelBrandTester = apparelBrandTester,
                )
            }
        }
    }
}
