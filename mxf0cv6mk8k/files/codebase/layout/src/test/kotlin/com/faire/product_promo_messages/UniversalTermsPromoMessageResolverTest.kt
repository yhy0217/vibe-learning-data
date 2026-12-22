package com.faire.product_promo_messages

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.StringTranslator
import com.faire.product_detail_page.UniversalTermsFirstOrderEligibilityChecker
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class UniversalTermsPromoMessageResolverTest {
    private val eligibilityChecker = mockk<UniversalTermsFirstOrderEligibilityChecker>()
    private val stringTranslator = mockk<StringTranslator>()
    private val resolver = UniversalTermsPromoMessageResolver(
        universalTermsFirstOrderEligibilityChecker = eligibilityChecker,
        stringTranslator = stringTranslator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val brand = Brand(token = brandToken.id, fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
    private val brandMinimum = moneyOf(100_00L, USD)
    private val product = LayoutProduct()

    @BeforeEach
    fun setUp() {
        every {
            stringTranslator.get("pdp.mobile.shipping_and_policies.universal_terms.first_order")
        } returns "90 days to pay and free returns on first order"
        every { eligibilityChecker.isFirstOrderWithBrand(retailerToken, brandToken) } returns true
        givenCreditCovers(brandMinimum, covers = true)
    }

    private fun givenCreditCovers(minimum: FaireMoney?, covers: Boolean) {
        every { eligibilityChecker.isCreditCoveringBrandMinimum(retailer, brand, minimum) } returns covers
    }

    private fun resolve(
        retailer: Retailer? = this.retailer,
        product: LayoutProduct = this.product,
        isMobileApp: Boolean = true,
    ): InformationMessage? = resolver.resolve(retailer, product, brand, brandMinimum, isMobileApp)

    @Test
    fun `returns the universal terms row on mobile for an eligible retailer`() {
        val message = resolve()

        with(message!!) {
            assertThat(type).isEqualTo(InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER)
            assertThat(style).isEqualTo(InformationMessage.Style.REGULAR)
            assertThat(position).isEqualTo(InformationMessage.Position.BOTTOM)
            assertThat(text).isEqualTo("90 days to pay and free returns on first order")
            assertThat(tooltip).isNull()
        }
    }

    @Test
    fun `returns null on web without checking eligibility`() {
        assertThat(resolve(isMobileApp = false)).isNull()

        verify(exactly = 0) { eligibilityChecker.isFirstOrderWithBrand(any(), any()) }
        verify(exactly = 0) { eligibilityChecker.isCreditCoveringBrandMinimum(any(), any(), any()) }
    }

    @Test
    fun `returns null when the credit does not cover the brand minimum`() {
        givenCreditCovers(brandMinimum, covers = false)

        assertThat(resolve()).isNull()
    }

    @Test
    fun `returns null without fetching credit when the retailer has ordered from the brand`() {
        every { eligibilityChecker.isFirstOrderWithBrand(retailerToken, brandToken) } returns false

        assertThat(resolve()).isNull()

        verify(exactly = 0) { eligibilityChecker.isCreditCoveringBrandMinimum(any(), any(), any()) }
    }

    @Test
    fun `returns null when logged out`() {
        assertThat(resolve(retailer = null)).isNull()
    }

    @Test
    fun `returns null for a non returnable product`() {
        val product = LayoutProduct(nonReturnableReason = Product.NonReturnableReason.HOLIDAY)

        assertThat(resolve(product = product)).isNull()
    }

    @Test
    fun `returns null for a product with an active required customization`() {
        val product = LayoutProduct(customizations = listOf(ProductCustomization(active = true, required = true)))

        assertThat(resolve(product = product)).isNull()
    }

    @Test
    fun `returns the row for a product whose required customization is inactive`() {
        val product = LayoutProduct(customizations = listOf(ProductCustomization(active = false, required = true)))

        assertThat(resolve(product = product)).isNotNull()
    }
}
