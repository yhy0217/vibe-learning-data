package com.faire.brand.banner

import com.faire.brand.seams.BrandPageUniversalTermsEligibilityChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.PromoDisplayText.PromoType.UNIVERSAL_TERMS
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerUniversalTermsProducerTest {
    private val universalTermsEligibilityChecker = mockk<BrandPageUniversalTermsEligibilityChecker>()
    private val stringTranslator = mockk<StringTranslator>()
    private val producer = BrandViewBannerUniversalTermsProducer(universalTermsEligibilityChecker, stringTranslator)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id)
    private val brand = Brand(token = brandToken.id)

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
    }

    @Test
    fun `returns the universal terms card for an eligible retailer`() {
        givenEligible(isEligible = true)

        val promo = producer.produce(brand, retailer)!!.toPromoDisplayText()

        assertThat(promo.type).isEqualTo(UNIVERSAL_TERMS)
        assertThat(promo.analyticsIdentifier).isEqualTo("universalTerms")
        assertThat(promo.title).isEqualTo("brand_view.universal_terms.label")
        assertThat(promo.modalInfo?.title).isEqualTo("brand_view.universal_terms.modal_title")
        assertThat(promo.modalInfo?.description).isEqualTo("brand_view.universal_terms.modal_description")
    }

    @Test
    fun `returns null when the retailer is not eligible`() {
        givenEligible(isEligible = false)

        assertThat(producer.produce(brand, retailer)).isNull()
    }

    @Test
    fun `returns null for a logged out viewer without checking eligibility`() {
        assertThat(producer.produce(brand, retailer = null)).isNull()

        verify(exactly = 0) { universalTermsEligibilityChecker.isUniversalTermsFirstOrderEligible(any(), any()) }
    }

    private fun givenEligible(isEligible: Boolean) {
        every { universalTermsEligibilityChecker.isUniversalTermsFirstOrderEligible(retailerToken, brandToken) } returns isEligible
    }
}
