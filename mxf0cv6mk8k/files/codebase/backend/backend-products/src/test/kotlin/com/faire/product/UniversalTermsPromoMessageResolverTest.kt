package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.discovery_terms.DiscoveryTermsCalculator
import com.faire.localization.StringTranslator
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class UniversalTermsPromoMessageResolverTest {
    private val discoveryTermsCalculator = mockk<DiscoveryTermsCalculator>()
    private val stringTranslator = mockk<StringTranslator>()
    private val resolver = UniversalTermsPromoMessageResolver(discoveryTermsCalculator, stringTranslator)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val product = Product()

    @BeforeEach
    fun setUp() {
        every {
            stringTranslator.get("pdp.mobile.shipping_and_policies.universal_terms.first_order")
        } returns "90 days to pay and free returns on first order"
        givenEligible(true)
    }

    private fun givenEligible(isEligible: Boolean) {
        every {
            discoveryTermsCalculator.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)
        } returns isEligible
    }

    private fun resolve(
        retailer: Retailer? = this.retailer,
        product: Product = this.product,
        isMobileApp: Boolean = true,
    ): InformationMessage? = resolver.resolve(retailer, product, brandToken, isMobileApp)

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

        verify(exactly = 0) { discoveryTermsCalculator.isUniversalTermsFirstOrderEligible(any(), any()) }
    }

    @Test
    fun `returns null for a retailer who is not eligible`() {
        givenEligible(false)

        assertThat(resolve()).isNull()
    }

    @Test
    fun `returns null when logged out`() {
        assertThat(resolve(retailer = null)).isNull()
    }

    @Test
    fun `returns null for a non returnable product`() {
        val product = Product(nonReturnableReason = Product.NonReturnableReason.HOLIDAY)

        assertThat(resolve(product = product)).isNull()
    }

    @Test
    fun `returns null for a product with an active required customization`() {
        val product = Product(customizations = listOf(ProductCustomization(active = true, required = true)))

        assertThat(resolve(product = product)).isNull()
    }

    @Test
    fun `returns the row for a product whose required customization is inactive`() {
        val product = Product(customizations = listOf(ProductCustomization(active = false, required = true)))

        assertThat(resolve(product = product)).isNotNull()
    }

    @Test
    fun `returns null when the eligibility lookup fails`() {
        every {
            discoveryTermsCalculator.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)
        } throws IllegalStateException("replica unavailable")

        assertThat(resolve()).isNull()
    }
}
