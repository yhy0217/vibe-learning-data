package com.faire.carts.nudges

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.DdpAdjustedApplicableBenefitsByBrandProducer
import com.faire.carts.producers.DdpWhitelistedByBrandTokenProducer
import com.faire.carts.producers.FaireSourceInsiderInformationMessageProducer
import com.faire.carts.producers.HasInsiderWaivingThresholdOfferProducer
import com.faire.carts.producers.IsEligibleForInsiderTrackingProducer
import com.faire.carts.producers.RetailerProducer
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class FaireSourceInsiderMessagingHelper @Inject constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
    private val faireSourceInsiderInformationMessageProducer: FaireSourceInsiderInformationMessageProducer,
    private val retailerProducer: RetailerProducer,
    private val hasInsiderWaivingThresholdOfferProducer: HasInsiderWaivingThresholdOfferProducer,
    private val isEligibleForInsiderTrackingProducer: IsEligibleForInsiderTrackingProducer,
    private val ddpWhitelistedByBrandTokenProducer: DdpWhitelistedByBrandTokenProducer,
    private val ddpAdjustedApplicableBenefitsByBrandProducer: DdpAdjustedApplicableBenefitsByBrandProducer,
) {
    fun resolveInsiderMessaging(
        cartRetailer: CartRetailer,
        sessionData: SessionData,
        brands: Map<Token<BRAND>, CartBrand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        currencyUnit: CurrencyUnit,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): FaireSourceInsiderMessaging {
        val insiderBenefitServiceRetailer = cartRetailer.toInsiderFreeShippingCheckerRetailer()
        val insiderBenefitsByBrand = if (
            insiderBenefitServiceRetailer.hasActiveMembership() ||
            insiderEligibilityService.hasEligibleMembership(insiderBenefitServiceRetailer.token)
        ) {
            insiderBenefitService.getBenefitsByBrands(
                retailer = insiderBenefitServiceRetailer,
                brands = brands.values.map { it.toInsiderBenefitsFetcherBrand() },
            )
        } else {
            mapOf()
        }
        val ddpWhitelistedByBrandToken = ddpWhitelistedByBrandTokenProducer.produces(brands.keys)
        return faireSourceInsiderInformationMessageProducer.produce(
            cartRetailer = cartRetailer,
            retailer = retailerProducer.produce(cartRetailer),
            brands = brands,
            brandStats = brandStats,
            currencyUnit = currencyUnit,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivingThresholdOfferProducer.produce(cartRetailer, sessionData),
            isEligibleForInsiderTracking = isEligibleForInsiderTrackingProducer.produce(
                cartRetailer = cartRetailer,
                validatedGetCartRequest = validatedGetCartRequest,
            ),
            ddpAdjustedBenefitsByBrand = ddpAdjustedApplicableBenefitsByBrandProducer.produces(
                applicableBenefitsByBrand = insiderBenefitsByBrand,
                ddpWhitelistedByBrandToken = ddpWhitelistedByBrandToken,
            ),
        )
    }
}
