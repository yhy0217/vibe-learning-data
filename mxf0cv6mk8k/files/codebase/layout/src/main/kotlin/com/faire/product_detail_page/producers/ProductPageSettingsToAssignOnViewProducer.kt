package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.enrichment.products.AssignOnViewSettingValidator
import com.faire.enrichment.products.producers.AutoSwatchAssignmentSettingProducer.AutoSwatchAssignmentSetting
import com.faire.pdp.producers.VerifiedPriceBadgeGate
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.ListingQualitySettingsToAssignProducer.ListingQualitySettingsToAssign
import com.faire.proto.badges.BadgeList
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The setting names the client records assignment for when the page renders.
 *
 * Every name here is emitted **regardless of the setting's value**, so the control arm is recorded too.
 * Emitting only where a treatment renders would drop the baseline and leave the experiment unreadable;
 * audience criteria still apply on the client, at assignment time. A port that "optimizes" by reading the
 * setting before adding its name breaks the experiment silently rather than failing a test.
 */
@Singleton
@RunOnRequestThread
internal class ProductPageSettingsToAssignOnViewProducer @Inject constructor(
    private val assignOnViewSettingValidator: AssignOnViewSettingValidator,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        badgeList: BadgeList?,
        badgeSlots: ProductHeaderTagBadgeSlots,
        autoSwatchAssignmentSetting: Map<Token<PRODUCT>, AutoSwatchAssignmentSetting>,
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken,
        suggestedOrdersSectionOutput: SuggestedOrdersSectionOutput,
        listingQualitySettingsToAssign: ListingQualitySettingsToAssign,
    ): SettingsToAssignOnPageView {
        val settingsToAssign = listOfNotNull(
            autoSwatchAssignmentSetting[productToken]?.settingToAssign,
            suggestedOrdersSectionOutput.settingToAssign,
        ) + listingQualitySettingsToAssign.settings

        val validatedSettingNames = assignOnViewSettingValidator.getValidatedSettingNames(productToken, settingsToAssign)
        val badgeSettingNames = badgeList?.badgeXpSettings ?: listOf()

        // The header tag row's slots are fetched with their own badge types, so they can surface a badge
        // the shared list does not. BadgeLimiter stops accumulating xpSettings once a badge fills the
        // slot, so a badge only a restricted fetch surfaces would otherwise never be assigned.
        val slotBadgeSettingNames = badgeSlots.demandSignals?.badgeXpSettings.orEmpty() +
            badgeSlots.previouslyOrdered?.badgeXpSettings.orEmpty()

        val verifiedPriceBadgeSettingNames = VerifiedPriceBadgeGate.settingNamesToAssign(verifiedExternalPrices.verifiedExternalPrices)

        return SettingsToAssignOnPageView(
            (
                validatedSettingNames + badgeSettingNames + slotBadgeSettingNames +
                    verifiedPriceBadgeSettingNames
                ).toSet(),
        )
    }

    data class SettingsToAssignOnPageView(
        val settingNames: Set<String>,
    )
}
