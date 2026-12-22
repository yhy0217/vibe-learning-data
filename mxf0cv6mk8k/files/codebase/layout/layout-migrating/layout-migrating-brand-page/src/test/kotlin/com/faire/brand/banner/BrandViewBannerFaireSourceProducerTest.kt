package com.faire.brand.banner

import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.FAIRE_SOURCE_CARDS
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_SOURCE_ELIGIBLE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerFaireSourceProducerTest {
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker = mockk()

    private val stringTranslator: StringTranslator = FakeEnglishStringTranslator()
    private val producer = BrandViewBannerFaireSourceProducer(
        stringTranslator = stringTranslator,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )

    @Test
    fun `returns null when retailer is not an FBF benefits retailer`() {
        assertThat(producer.produce(brand = benefitsBrand(), isFbfBenefitsRetailer = false)).isNull()
    }

    @Test
    fun `returns null when brand is not an FBF benefits brand`() {
        val brand = brandWithStatus(FulfilledByFaireStatusType.NOT_ENROLLED)
        every { faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(FulfilledByFaireStatusType.NOT_ENROLLED) } returns false

        assertThat(producer.produce(brand = brand, isFbfBenefitsRetailer = true)).isNull()
    }

    @Test
    fun `returns null when brand status and active are both null`() {
        // An inactive brand is fetched with only a few fields, so both fulfilledByFaireStatus and active are null and
        // the brand is treated as not benefits-eligible.
        assertThat(producer.produce(brand = Brand(), isFbfBenefitsRetailer = true)).isNull()
    }

    @Test
    fun `throws when brand status is null but active is set`() {
        val brand = Brand(active = true)

        assertThatThrownBy {
            producer.produce(brand = brand, isFbfBenefitsRetailer = true)
        }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `returns faire source banner when retailer is eligible and brand is an FBF benefits brand`() {
        val result = producer.produce(brand = benefitsBrand(), isFbfBenefitsRetailer = true)!!

        assertThat(result.type).isEqualTo(FAIRE_SOURCE_ELIGIBLE)
        assertThat(result.title).isEqualTo(stringTranslator.get("brand_page.faire_source.banner.title"))

        val promoDisplayText = result.toPromoDisplayText()
        assertThat(promoDisplayText.ctaText).isEqualTo(stringTranslator.get("brand_view.promo.cta.see_details"))
        assertThat(promoDisplayText.icon).isEqualTo(
            FaireIcon(type = FAIRE_SOURCE_CARDS, color = "#735B21", backgroundColor = "#F6F2E8"),
        )
        // The faire source banner defers the CTA to the client via FaireSourceMetaData.
        assertThat(promoDisplayText.ctaNavigationAction!!.deferredToClientAction!!.faireSourceMetaData).isNotNull()
    }

    private fun benefitsBrand(): Brand {
        val status = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
        every { faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(status) } returns true
        return brandWithStatus(status)
    }

    private fun brandWithStatus(status: FulfilledByFaireStatusType): Brand {
        return Brand(active = true, fulfilledByFaireStatus = status)
    }
}
