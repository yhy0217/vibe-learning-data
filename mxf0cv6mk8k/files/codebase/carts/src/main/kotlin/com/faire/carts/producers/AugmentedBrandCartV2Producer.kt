package com.faire.carts.producers

import com.faire.carts.actions.PromoHighlighter
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BADGE
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This producer should only take in inputs that themselves need the list of BrandCartV2 objects to be produced.
 * Long term, we should be able to get rid of this producer by refactoring the inputs to instead take in just
 * the data they need, rather than entire protos
 */
@Singleton
internal class AugmentedBrandCartV2Producer @Inject constructor(
    private val promoHighlighter: PromoHighlighter,
    private val faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        brandCarts: List<BrandCartV2>,
        insiderMessagingByBrand: Map<Token<BRAND>, InsiderMessagingData>,
        @IsEligibleForInsiderTracking isEligibleForInsiderTracking: Boolean,
        @HasInsiderWaivedThresholdOffer hasInsiderWaivedThresholdOffer: Boolean,
    ): List<BrandCartV2> {
        val suppressInsiderShippingMessaging = faireFundedGuaranteedShippingEligibilityChecker
            .isRetailerOnFlatRateFaireFundedGuaranteedShipping(cartRetailer.token)
        val brandCartsWithInsiderMessaging = brandCarts.map { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val messaging = insiderMessagingByBrand[brandToken] ?: return@map brandCart
            val insiderLabel = messaging.redesignedInsiderLabel.takeUnless { suppressInsiderShippingMessaging }

            if (isEligibleForInsiderTracking) {
                val currentStatusBadge = brandCart.statusBadge
                val waivedThresholdMessage = if (hasInsiderWaivedThresholdOffer && !suppressInsiderShippingMessaging) {
                    messaging.belowCheckInsiderInformationMessage
                } else {
                    null
                }
                brandCart.copy(
                    insiderBenefits = messaging.insiderBenefits,
                    insiderLabel = insiderLabel,
                    insiderInformationMessage = waivedThresholdMessage,
                    statusBadge = if (currentStatusBadge?.type == FAIRE_SOURCE_BADGE) currentStatusBadge else null,
                    insiderInformationMessages = listOfNotNull(waivedThresholdMessage),
                )
            } else {
                brandCart.copy(
                    insiderBenefits = messaging.insiderBenefits,
                    insiderLabel = insiderLabel,
                    insiderInformationMessage = messaging.belowCheckInsiderInformationMessage
                        .takeUnless { suppressInsiderShippingMessaging },
                    statusBadge = if (suppressInsiderShippingMessaging) {
                        brandCart.statusBadge
                    } else {
                        messaging.statusBadge ?: brandCart.statusBadge
                    },
                    insiderInformationMessages = messaging.generalInsiderInformationMessages
                        .takeUnless { suppressInsiderShippingMessaging }
                        ?: listOf(),
                )
            }
        }

        // TODO (quinn): Completely refactor promo highlighting to produce a status by brand token
        //  that we can use to update this in sequence
        return promoHighlighter.highlight(brandCartsWithInsiderMessaging)
    }
}
