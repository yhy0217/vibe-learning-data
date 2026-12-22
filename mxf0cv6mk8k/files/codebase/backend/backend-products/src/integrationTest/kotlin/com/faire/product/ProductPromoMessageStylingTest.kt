package com.faire.product

import com.faire.brand.promos.PromotionalEventTestUtils
import com.faire.brand.promos.createMarketPromoCollection
import com.faire.brand.promos.createPromoCollection
import com.faire.category.CategoryTestUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent.Style
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.MARKET_PROMO
import com.faire.proto.data.Product
import com.faire.retailers.admin.confirmRetailerIdentity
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductPromoMessageStylingTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var promotionalEventTestUtils: PromotionalEventTestUtils

    @Inject
    private lateinit var categoryTestUtils: CategoryTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var testBrand: Brand
    private lateinit var testBrandProduct: Product
    private lateinit var brandTester: BrandUserTester
    private val numberOfStockists = 5

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val defaultColour = "333333"
    private val marketColour = "EFF9F3"

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        categoryTestUtils.createCategoriesForTest()

        // we need RunJobs here so that ActuallyUpdateBrandProductCountsJob runs
        retailerUser = retailerUserTesterFactory.signUp { setRetailerDefaultAddress() }
        adminUserTesterFactory.getOrCreateDefault().confirmRetailerIdentity(retailerUser.retailerToken)

        testBrand = brandBuilderProvider.get().setNumberOfStockists(numberOfStockists).build()
        brandTester = brandUserTesterFactory.signUp(testBrand.token!!)

        testBrandProduct = productBuilderProvider.get()
            .setTaxonomyType("Bath Caddy")
            .build(brand = testBrand)
    }

    @RunJobs
    @Test
    fun `brand promo text is sale orange outside Market`() {
        createBrandPromo(
            brandTester = brandTester,
            freeShipping = true,
            discountBps = 16_00L,
        )

        val messages = retailerUser.getProductPromoMessages(testBrandProduct.token!!).promoMessages
        val brandPromo = messages.single { it.type == InformationMessage.Type.BRAND_PROMO }
        assertThat(brandPromo.textColor).isEqualTo("7D3E1E")
        assertThat(brandPromo.iconUrl).isNull()
        messages.filter { it.type != InformationMessage.Type.BRAND_PROMO }.forEach {
            assertThat(it.textColor).isEqualTo(defaultColour)
        }
    }

    @RunJobs
    @Test
    fun `promo messages have market text color, icon, and type with Market active`() {
        val now = clock.currentDateTime()
        promotionalEventTestUtils.createPromotionalEvent(
            startAt = now,
            endAt = now.plusDays(30),
            mainStyle = Style(
                textColor = marketColour,
                backgroundColor = "303030",
                badgeBackgroundColor = "404040",
            ),
        )

        brandTester.createMarketPromoCollection(
            childPromos = listOf(
                BrandPromo(
                    minimumCents = 100_00L,
                    discountBps = 10_00L,
                ),
            ),
        )

        retailerUser.getProductPromoMessages(testBrandProduct.token!!).promoMessages.forEach { informationMessage ->
            if (informationMessage.type != InformationMessage.Type.FIRST_ORDER_PROMO) {
                assertThat(informationMessage.type).isEqualTo(MARKET_PROMO)
                assertThat(informationMessage.textColor).isEqualTo(marketColour)
                assertThat(informationMessage.iconUrl).isNull()
            }
        }
    }

    private fun createBrandPromo(
        brandTester: BrandUserTester,
        freeShipping: Boolean,
        discountBps: Long?,
        discountCents: Long? = null,
    ): String {
        return brandTester.createPromoCollection(
            endAt = clock.currentDateTime().plusDays(20),
            childPromos = listOf(
                BrandPromo(
                    minimumCents = 500_00L,
                    freeShipping = freeShipping,
                    discountBps = discountBps,
                    discountCents = discountCents,
                ),
            ),
        ).token!!
    }
}
