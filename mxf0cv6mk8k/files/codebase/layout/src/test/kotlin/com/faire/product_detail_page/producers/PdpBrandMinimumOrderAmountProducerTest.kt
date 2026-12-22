package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerOrderMinimumOverride
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpBrandMinimumOrderAmountProducerTest {
    private val brandMinimums = mockk<BrandMinimums>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher>()
    private val userSessionCurrencyProvider = mockk<CoreUserSessionCurrencyProvider>()

    private val producer = PdpBrandMinimumOrderAmountProducer(
        brandMinimums = brandMinimums,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    private val brand = Brand(
        token = BRAND_TOKEN.id,
        firstOrderMinimumAmountCents = 150_00,
        reorderMinimumAmountCents = 75_00,
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val fbfBenefitsBrand = brand.copy(
        fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
    )
    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "CAN")

    private val brandMinimumsRetailer = BrandMinimums.BrandMinimumsRetailer(
        token = RETAILER_TOKEN,
        orderMinimumOverrides = listOf(RetailerOrderMinimumOverride(brandToken = BRAND_TOKEN.id)),
        country = Country.CAN,
        state = null,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val retailerMinimum = moneyOf(200_00, CAD)
    private val loggedOutMinimum = moneyOf(150_00, CAD)

    @BeforeEach
    fun setUp() {
        every { userSessionCurrencyProvider.get() } returns CAD
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(any(), any()) } returns false
        every { layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(BRAND_TOKEN)) } returns brandMinimumsRetailer
    }

    @Test
    fun `produces the retailer's effective minimum in the session currency`() {
        stubMinimums(brand)

        assertThat(producer.produces(brand, retailer)).isEqualTo(retailerMinimum)
    }

    @Test
    fun `produces the logged-out minimum when there is no retailer`() {
        stubMinimums(brand)

        assertThat(producer.produces(brand, retailer = null)).isEqualTo(loggedOutMinimum)
    }

    @Test
    fun `hides the brand minimum of a Faire Source brand shown to a Faire Source eligible retailer`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(fbfBenefitsBrand, retailer) } returns true
        stubMinimums(fbfBenefitsBrand)

        assertThat(producer.produces(fbfBenefitsBrand, retailer)).isNull()
    }

    private fun stubMinimums(brand: Brand) {
        val brandMinimumsBrand = LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand)
        every {
            brandMinimums.getEffectiveBrandMinimum(brandMinimumsRetailer, brandMinimumsBrand, CAD)
        } returns retailerMinimum
        every { brandMinimums.getEffectiveBrandMinimum(null, brandMinimumsBrand, CAD) } returns loggedOutMinimum
    }
}
