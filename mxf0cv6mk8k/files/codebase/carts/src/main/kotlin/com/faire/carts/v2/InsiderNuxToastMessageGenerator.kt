package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullValues
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.isZero
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.protos.getEffectiveThresholdAmount
import com.faire.core.protos.hasThresholdFreeShipping
import com.faire.core.protos.hasUnconditionalFreeShipping
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_KEY_ICON_URL
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderSettingV2.INSIDER_SURFACE_COLOR
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class InsiderNuxToastMessageGenerator @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val moneyChanger: MoneyChanger,
) {

    /**
     * Per-brand Insider free-shipping toast messages for the add-to-cart NUX experience. Returns an
     * entry only for Insider-eligible brands — those offering Insider free shipping (unconditional
     * or threshold-based); callers gate on the experiment and the TRIAL/EVERGREEN experience state
     * before calling.
     */
    fun buildNuxToastMessages(
        experienceState: InsiderExperienceState,
        applicableInsiderBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandToItemTotal: Map<Token<BRAND>, FaireMoney>,
        brandsOverBrandMinimum: Map<Token<BRAND>, Boolean>,
        currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND>, InformationMessage> {
        val isTrial = when (experienceState) {
            InsiderExperienceState.TRIAL -> true
            InsiderExperienceState.EVERGREEN -> false
            InsiderExperienceState.UNENROLLED -> return mapOf()
        }
        return applicableInsiderBenefits.mapNotNullValues { (brandToken, benefits) ->
            buildNuxToastMessageForBrand(
                isTrial = isTrial,
                benefits = benefits,
                brandOrderTotal = brandToItemTotal[brandToken] ?: moneyOf(0L, currencyUnit),
                aboveBrandMinimum = brandsOverBrandMinimum[brandToken] ?: false,
                currencyUnit = currencyUnit,
            )
        }
    }

    private fun buildNuxToastMessageForBrand(
        isTrial: Boolean,
        benefits: ApplicableMembershipBenefits,
        brandOrderTotal: FaireMoney,
        aboveBrandMinimum: Boolean,
        currencyUnit: CurrencyUnit,
    ): InformationMessage? {
        // Only brands offering Insider free shipping are eligible for the toast.
        if (!benefits.hasUnconditionalFreeShipping() && !benefits.hasThresholdFreeShipping()) return null

        val threshold = benefits.getEffectiveThresholdAmount()
            ?.let { moneyChanger.convert(it, currencyUnit) }
            ?: moneyOf(0L, currencyUnit)
        val amountMissing = (threshold - brandOrderTotal).coerceAtLeast(0)
        val thresholdMet = benefits.hasThresholdFreeShipping() && amountMissing.isZero()
        // T0 / unconditional free shipping always shows "unlocked", bypassing the brand-minimum gate
        // to match product-tile behaviour.
        val unlocked = benefits.hasUnconditionalFreeShipping() || (aboveBrandMinimum && thresholdMet)
        val thresholdArg = mapOf("threshold" to moneyFormatter.format(threshold, showCents = MoneyFormatter.ShowCents.NONZERO))
        val amountMissingArg =
            mapOf("amountMissing" to moneyFormatter.format(amountMissing, showCents = MoneyFormatter.ShowCents.NONZERO))

        val baseMessage = when {
            unlocked && isTrial -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.trial.unlocked"),
                type = INSIDER_UPSELL,
            )

            unlocked -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.evergreen.unlocked"),
                type = INSIDER_UPSELL,
            )

            !aboveBrandMinimum && isTrial -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.trial.advertise", thresholdArg),
                type = INSIDER_UPSELL,
            )

            !aboveBrandMinimum -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.evergreen.advertise", thresholdArg),
                type = INSIDER_UPSELL,
            )

            isTrial -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.trial.add", amountMissingArg),
                type = INSIDER_UNDER_THRESHOLD,
            )

            else -> InformationMessage(
                title = stringTranslator.get("cart.insider_nux_toast.evergreen.add", amountMissingArg),
                type = INSIDER_UNDER_THRESHOLD,
            )
        }

        return baseMessage.copy(
            backgroundColor = settings.get(INSIDER_SURFACE_COLOR),
            iconUrl = settings.get(INSIDER_KEY_ICON_URL),
        )
    }
}
