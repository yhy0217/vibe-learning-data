package com.faire.carts.producers

import com.faire.carts.ReachedMinimumCalculator
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.InsiderNuxToastMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.associateFilterNotNullValues
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.CurrentUser
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.InformationMessage
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class InsiderNuxToastMessageProducer @Inject constructor(
    private val settings: Settings,
    private val coreInsiderNuxService: CoreInsiderNuxService,
    private val insiderNuxToastMessageGenerator: InsiderNuxToastMessageGenerator,
    private val moneyChanger: MoneyChanger,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        retailer: CartRetailer,
        brandCartsV2: List<BrandCartV2>,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        @CurrentUser currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND>, InformationMessage> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return mapOf()
        // Non-assigning read: see [INSIDER_NUX_XP_260508]. Do not switch to getAndRecordAssignment here.
        if (!settings.get(retailerSessionData, INSIDER_NUX_XP_260508)) return mapOf()

        val experienceState = coreInsiderNuxService.getInsiderExperienceState(
            retailer.token,
            retailer.insiderMemberships,
        )
        if (experienceState == InsiderExperienceState.UNENROLLED) return mapOf()
        if (!coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(retailer.insiderMemberships)) return mapOf()

        val brandTotalsAfterDiscounts = brandCartsV2.associateFilterNotNullValues { brandCartV2 ->
            val convertedPromoValue = brandCartV2.brandPromos.sumByFaireMoney(currencyUnit) {
                moneyChanger.convert(it.promotionValue ?: moneyOf(0, currencyUnit), currencyUnit)
            }
            brandCartV2.brandToken!!.toToken<BRAND>() to brandCartV2.total?.plus(convertedPromoValue)
        }
        val brandsOverBrandMinimum = brandCartsV2.associate { brandCartV2 ->
            brandCartV2.brandToken!!.toToken<BRAND>() to ReachedMinimumCalculator.isAboveMinimum(brandCartV2)
        }

        return insiderNuxToastMessageGenerator.buildNuxToastMessages(
            experienceState = experienceState,
            applicableInsiderBenefits = applicableBenefitsByBrand,
            brandToItemTotal = brandTotalsAfterDiscounts,
            brandsOverBrandMinimum = brandsOverBrandMinimum,
            currencyUnit = currencyUnit,
        )
    }
}
