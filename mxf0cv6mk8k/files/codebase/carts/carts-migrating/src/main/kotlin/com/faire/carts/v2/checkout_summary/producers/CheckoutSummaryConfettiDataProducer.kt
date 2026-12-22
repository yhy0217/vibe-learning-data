package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.checkout_summary.CheckoutSummaryIsFirstTimeInsiderSelected
import com.faire.carts.v2.checkout_summary.CheckoutSummaryRecoverFromUnpaid
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isUSRetailer
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ConfettiDetail
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutSummaryConfettiDataProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {

    @Produces
    fun produce(
        retailer: Retailer,
        insiderMembershipAndBenefitsData: InsiderMembershipAndBenefitsData,
        @CheckoutSummaryRecoverFromUnpaid recoverFromUnpaid: Boolean?,
        @CheckoutSummaryIsFirstTimeInsiderSelected isFirstTimeInsiderSelected: Boolean,
    ): ConfettiData {
        val showConfettiAnimation = (
            recoverFromUnpaid == true ||
                (isFirstTimeInsiderSelected && insiderMembershipAndBenefitsData.insiderMembershipState != ACTIVE)
            )
        val checkoutSummaryConfettiDetail = if (showConfettiAnimation) {
            val message = when {
                recoverFromUnpaid == true -> {
                    stringTranslator.get("emails.insider_membership_state_update.subject_when_resume_unpaid_v2")
                }
                !retailer.isUSRetailer() -> {
                    stringTranslator.get("checkout.insider_upsell_confetti_eu")
                }
                else -> {
                    stringTranslator.get("checkout.insider_upsell_confetti_us")
                }
            }
            ConfettiDetail(message)
        } else {
            null
        }

        return ConfettiData(showConfettiAnimation, checkoutSummaryConfettiDetail)
    }
}

class ConfettiData(
    val showConfettiAnimation: Boolean,
    val confettiDetail: ConfettiDetail?,
)
