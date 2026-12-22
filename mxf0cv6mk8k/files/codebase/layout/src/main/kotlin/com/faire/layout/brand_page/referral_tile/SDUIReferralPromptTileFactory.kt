package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.server_driven_ui_converters.utils.SDUITileContainerFactory
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.Image
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.RecordMilestoneAction
import com.faire.proto.data.ReferralCandidate
import com.faire.proto.data.ReferralPromptTile
import com.faire.proto.data.Tile
import com.faire.proto.data.UserMilestone.RetailerMilestone
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Days
import org.joda.time.Months
import org.joda.time.Weeks

private const val TITLE_KEY = "layout.brand_page.referral_tile.title"
private const val SUB_COPY_KEY = "layout.brand_page.referral_tile.sub_copy"
private const val SUB_COPY_IMMERSIVE_KEY = "layout.brand_page.referral_tile.sub_copy.immersive"
private const val CTA_REFER_KEY = "layout.brand_page.referral_tile.cta.refer"
private const val CTA_REMIND_KEY = "layout.brand_page.referral_tile.cta.remind"
private const val SUBMITTED_REFERRAL_KEY = "layout.brand_page.referral_tile.submitted.referral"
private const val SUBMITTED_REMINDER_KEY = "layout.brand_page.referral_tile.submitted.reminder"
private const val SUBMITTED_TITLE_REFERRAL_KEY = "layout.brand_page.referral_tile.submitted_title.referral"
private const val SUBMITTED_TITLE_REMINDER_KEY = "layout.brand_page.referral_tile.submitted_title.reminder"
private const val SUBMITTED_SUB_COPY_KEY = "layout.brand_page.referral_tile.submitted_sub_copy"
private const val DISMISSED_KEY = "layout.brand_page.referral_tile.dismissed"
private const val DISMISSED_SUB_COPY_KEY = "layout.brand_page.referral_tile.dismissed_sub_copy"
private const val MODAL_CTA_SEND_REFERRAL_KEY = "layout.brand_page.referral_tile.modal.cta.send_referral"
private const val MODAL_CTA_SEND_REMINDER_KEY = "layout.brand_page.referral_tile.modal.cta.send_reminder"
private const val MODAL_SUB_COPY_POS_KEY = "layout.brand_page.referral_tile.modal.sub_copy.pos"
private const val MODAL_SUB_COPY_SEARCH_KEY = "layout.brand_page.referral_tile.modal.sub_copy.search"
private const val MODAL_SUB_COPY_PRIOR_REFERRAL_TODAY_KEY =
    "layout.brand_page.referral_tile.modal.sub_copy.prior_referral.today"
private const val MODAL_SUB_COPY_PRIOR_REFERRAL_YESTERDAY_KEY =
    "layout.brand_page.referral_tile.modal.sub_copy.prior_referral.yesterday"
private const val MODAL_SUB_COPY_PRIOR_REFERRAL_DAYS_KEY =
    "layout.brand_page.referral_tile.modal.sub_copy.prior_referral.days"
private const val MODAL_SUB_COPY_PRIOR_REFERRAL_WEEKS_KEY =
    "layout.brand_page.referral_tile.modal.sub_copy.prior_referral.weeks"
private const val MODAL_SUB_COPY_PRIOR_REFERRAL_MONTHS_KEY =
    "layout.brand_page.referral_tile.modal.sub_copy.prior_referral.months"
private const val MODAL_SUB_COPY_FALLBACK_KEY = "layout.brand_page.referral_tile.modal.sub_copy.fallback"
private const val LOGGING_INSTANCE_IDENTIFIER_PREFIX = "r2b_referral_tile:"
private const val WEEKS_SHOWN_AS_DAYS = 2
private const val WEEKS_SHOWN_AS_WEEKS = 8

@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class SDUIReferralPromptTileFactory @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val clock: Clock,
) {
    fun buildTile(candidate: ReferralTileCandidate, tilePosition: Int, immersiveImages: List<Image>?): Tile {
        val row = candidate.row
        val variant = ReferralTileCopyVariant.of(row.sourceType, candidate.priorReferralSentAt != null)
        val args = mapOf(
            "displayName" to candidate.displayName,
            "maxReward" to moneyFormatter.format(candidate.maxReward, showCents = MoneyFormatter.ShowCents.NEVER),
        )
        val isReminder = variant == ReferralTileCopyVariant.PRIOR_REFERRAL
        val ctaLabel = stringTranslator.get(if (isReminder) CTA_REMIND_KEY else CTA_REFER_KEY, args)
        return SDUITileContainerFactory.createTileContainer(
            loggingSpec = SDUITileContainerFactory.TileLoggingSpec(
                instanceIdentifier = LOGGING_INSTANCE_IDENTIFIER_PREFIX + row.entityToken,
                tilePosition = tilePosition,
            ),
            onView = listOf(
                Action(
                    recordMilestone = RecordMilestoneAction(
                        milestone = RetailerMilestone.R2B_BYML_REFERRAL_TILE_SEEN,
                        milestoneName = RetailerMilestone.R2B_BYML_REFERRAL_TILE_SEEN.name,
                        frequency = RecordMilestoneAction.MilestoneFrequency.UNTHROTTLED,
                    ),
                ),
            ),
            onClick = listOf(
                Action(
                    openModal = OpenModalAction(
                        openSingleBrandReferralModal = OpenModalAction.OpenSingleBrandReferralModal(
                            entityType = row.entityType,
                            entityToken = row.entityToken,
                        ),
                    ),
                ),
            ),
        ).copy(
            referralPromptTile = ReferralPromptTile(
                title = stringTranslator.get(TITLE_KEY, args),
                subCopy = stringTranslator.get(if (immersiveImages != null) SUB_COPY_IMMERSIVE_KEY else SUB_COPY_KEY, args),
                displayName = candidate.displayName,
                ctaLabel = ctaLabel,
                entityType = row.entityType,
                entityToken = row.entityToken,
                entryPoint = ReferralCandidate.EntryPoint.BYML_CAROUSEL,
                heroImageType = row.heroImageType,
                heroImage = immersiveImages?.first() ?: candidate.heroImage,
                avatarImage = candidate.avatarImage,
                inputRequired = candidate.inputRequired,
                onDismiss = listOf(),
                submittedText = stringTranslator.get(
                    if (isReminder) SUBMITTED_REMINDER_KEY else SUBMITTED_REFERRAL_KEY,
                ),
                dismissedText = stringTranslator.get(DISMISSED_KEY),
                submittedTitle = stringTranslator.get(
                    if (isReminder) SUBMITTED_TITLE_REMINDER_KEY else SUBMITTED_TITLE_REFERRAL_KEY,
                    args,
                ),
                submittedSubCopy = stringTranslator.get(SUBMITTED_SUB_COPY_KEY),
                dismissedTitle = candidate.displayName,
                dismissedSubCopy = stringTranslator.get(DISMISSED_SUB_COPY_KEY),
                modalTitle = ctaLabel,
                modalSubCopy = modalSubCopy(variant, candidate, args),
                modalCtaLabel = stringTranslator.get(
                    if (isReminder) MODAL_CTA_SEND_REMINDER_KEY else MODAL_CTA_SEND_REFERRAL_KEY,
                ),
                secondaryImages = immersiveImages?.drop(1).orEmpty(),
                layout = immersiveImages?.let { ReferralPromptTile.Layout.LAYOUT_IMMERSIVE },
            ),
        )
    }

    private fun modalSubCopy(
        variant: ReferralTileCopyVariant,
        candidate: ReferralTileCandidate,
        args: Map<String, String>,
    ): String = when (variant) {
        ReferralTileCopyVariant.POS -> stringTranslator.get(MODAL_SUB_COPY_POS_KEY, args)
        ReferralTileCopyVariant.SEARCH -> stringTranslator.get(MODAL_SUB_COPY_SEARCH_KEY, args)
        ReferralTileCopyVariant.FALLBACK -> stringTranslator.get(MODAL_SUB_COPY_FALLBACK_KEY, args)
        ReferralTileCopyVariant.PRIOR_REFERRAL -> priorReferralSubCopy(candidate.priorReferralSentAt!!, args)
    }

    /**
     * One whole sentence per time unit, so each locale words "who you referred N weeks ago" itself instead of
     * splicing a translated fragment into a translated sentence.
     */
    private fun priorReferralSubCopy(sentAt: DateTime, args: Map<String, String>): String {
        val now = clock.currentDateTime()
        val days = Days.daysBetween(sentAt, now).days
        val weeks = Weeks.weeksBetween(sentAt, now).weeks
        return when {
            days < 1 -> stringTranslator.get(MODAL_SUB_COPY_PRIOR_REFERRAL_TODAY_KEY, args)
            days == 1 -> stringTranslator.get(MODAL_SUB_COPY_PRIOR_REFERRAL_YESTERDAY_KEY, args)
            weeks < WEEKS_SHOWN_AS_DAYS ->
                stringTranslator.get(MODAL_SUB_COPY_PRIOR_REFERRAL_DAYS_KEY, args + ("count" to days))
            weeks < WEEKS_SHOWN_AS_WEEKS ->
                stringTranslator.get(MODAL_SUB_COPY_PRIOR_REFERRAL_WEEKS_KEY, args + ("count" to weeks))
            else -> stringTranslator.get(
                MODAL_SUB_COPY_PRIOR_REFERRAL_MONTHS_KEY,
                args + ("count" to Months.monthsBetween(sentAt, now).months),
            )
        }
    }
}
