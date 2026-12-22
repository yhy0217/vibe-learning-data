package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryConfettiDataProducerTest {
    private val producer = CheckoutSummaryConfettiDataProducer(NoopStringTranslator())

    private val usRetailer = Retailer(country = "USA")
    private val ukRetailer = Retailer(country = "GBR")

    @Test
    fun `shows the resume confetti when recovering from unpaid`() {
        val confetti = produce(retailer = usRetailer, state = ACTIVE, recoverFromUnpaid = true)

        assertThat(confetti.showConfettiAnimation).isTrue()
        assertThat(confetti.confettiDetail?.message)
            .isEqualTo("emails.insider_membership_state_update.subject_when_resume_unpaid_v2")
    }

    @Test
    fun `shows the US confetti when a non-member first selects Insider`() {
        val confetti = produce(retailer = usRetailer, state = ELIGIBLE, isFirstTimeInsiderSelected = true)

        assertThat(confetti.showConfettiAnimation).isTrue()
        assertThat(confetti.confettiDetail?.message).isEqualTo("checkout.insider_upsell_confetti_us")
    }

    @Test
    fun `shows the EU confetti when a non-US non-member first selects Insider`() {
        val confetti = produce(retailer = ukRetailer, state = ELIGIBLE, isFirstTimeInsiderSelected = true)

        assertThat(confetti.confettiDetail?.message).isEqualTo("checkout.insider_upsell_confetti_eu")
    }

    @Test
    fun `shows no confetti when an active member selects Insider`() {
        val confetti = produce(retailer = usRetailer, state = ACTIVE, isFirstTimeInsiderSelected = true)

        assertThat(confetti.showConfettiAnimation).isFalse()
        assertThat(confetti.confettiDetail).isNull()
    }

    private fun produce(
        retailer: Retailer,
        state: Retailer.InsiderMembershipState,
        recoverFromUnpaid: Boolean? = null,
        isFirstTimeInsiderSelected: Boolean = false,
    ): ConfettiData {
        return producer.produce(
            retailer = retailer,
            insiderMembershipAndBenefitsData = InsiderMembershipAndBenefitsData(
                insiderBenefitsByBrand = mapOf(),
                insiderMembershipState = state,
            ),
            recoverFromUnpaid = recoverFromUnpaid,
            isFirstTimeInsiderSelected = isFirstTimeInsiderSelected,
        )
    }
}
