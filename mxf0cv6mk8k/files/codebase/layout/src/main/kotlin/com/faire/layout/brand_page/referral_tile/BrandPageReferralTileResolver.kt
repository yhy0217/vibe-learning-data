package com.faire.layout.brand_page.referral_tile

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.LegacyCarouselStyleSlateConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Image
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.referrals.r2b.R2BOneClickReferralTileArm
import com.faire.referrals.r2b.R2BSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CancellationException

private const val INCOMPLETE_EVENT_LOG_KEY = "r2b-byml-referral-tile-incomplete-decision-event"
private const val IMAGE_LOOKUP_FAILED_LOG_KEY = "r2b-byml-referral-tile-image-lookup-failed"

private const val MOBILE_MINIMUM_SLOT = 1

data class BrandPageReferralTileState(
    val retailerSessionData: RetailerSessionData,
    val decision: ReferralTileServingDecision,
    val arm: R2BOneClickReferralTileArm? = null,
)

/**
 * Places the referral tile into one screen size's copy of the BYML carousel. [place] gets the brand tiles in rendered
 * order, the screen size's [WebClientSize] and how many tiles that screen size shows per slide, and returns the tiles
 * to render. Every copy must keep the same brand tiles in the same order: each copy records its own brand impression
 * rows, and downstream tables dedupe them only when the rows are identical.
 */
fun interface ReferralTilePlacement {
    fun place(brandTiles: List<Tile>, viewport: WebClientSize, visibleTileCount: Int): List<Tile>
}

data class BrandPageReferralTileInsertion(
    val carouselOnView: List<Action>,
    val tilePlacement: ReferralTilePlacement? = null,
)

private val NONE = BrandPageReferralTileInsertion(carouselOnView = listOf())

@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
class BrandPageReferralTileResolver @Inject internal constructor(
    private val sduiReferralPromptTileFactory: SDUIReferralPromptTileFactory,
    private val referralTileDecisionRecorder: ReferralTileDecisionRecorder,
    private val referralTileImageSelector: ReferralTileImageSelector,
) {
    private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.R2B_REFERRALS))

    fun insert(state: BrandPageReferralTileState?, isImmersive: Boolean): BrandPageReferralTileInsertion {
        val type = state?.let(::classify) ?: return NONE
        if (type == ReferralTileDecision.WITHHELD_INELIGIBLE) return NONE

        val assignOnView = listOf(
            Action(
                assignSetting = AssignSettingAction(
                    settingName = R2BSetting.R2B_BYML_ONE_CLICK_REFERRAL_TILE_XP_261007.name,
                ),
            ),
        )
        val served = state.decision as? ReferralTileServingDecision.Served
        if (type != ReferralTileDecision.SERVED || served == null) {
            return BrandPageReferralTileInsertion(carouselOnView = assignOnView)
        }
        val immersiveImages by lazy { if (isImmersive) selectImmersiveImages(served.candidate) else null }
        return BrandPageReferralTileInsertion(
            carouselOnView = assignOnView,
            tilePlacement = { brandTiles, viewport, visibleTileCount ->
                insertAtLastVisibleSlot(
                    brandTiles,
                    viewport,
                    visibleTileCount,
                    served.candidate,
                    isImmersive,
                    immersiveImages,
                )
            },
        )
    }

    private fun selectImmersiveImages(candidate: ReferralTileCandidate): List<Image>? = try {
        referralTileImageSelector.select(candidate)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        slowLogger.warn(IMAGE_LOOKUP_FAILED_LOG_KEY, e) { "R2B referral tile image lookup failed" }
        null
    }

    /**
     * Puts the tile at the last slot the viewport shows on the first slide, or after the last brand when there are
     * fewer brands than that. On mobile the tile is never the first tile, even when the first slide shows fewer than
     * two tiles. Brands keep their positions among brands, matching the brand impression log; the tile carries its own
     * slot. An immersive carousel gets no tile when fewer than four tile images were found.
     */
    private fun insertAtLastVisibleSlot(
        brandTiles: List<Tile>,
        viewport: WebClientSize,
        visibleTileCount: Int,
        candidate: ReferralTileCandidate,
        isImmersive: Boolean,
        immersiveImages: List<Image>?,
    ): List<Tile> {
        if (isImmersive && immersiveImages == null) return brandTiles
        val slot = lastVisibleSlot(viewport, visibleTileCount, brandTiles.size)
        val tile = sduiReferralPromptTileFactory.buildTile(candidate, slot, immersiveImages)
        return brandTiles.take(slot) + tile + brandTiles.drop(slot)
    }

    /**
     * Records one decision per request. [carouselTiles] is one rendered copy of the carousel; with per-viewport
     * copies the caller passes the widest viewport's, so a served decision's `serverSlot` is that copy's index.
     * [xLargeVisibleTileCount] is the tiles per slide the rendered carousel style shows on XL desktop, which sets the
     * slot of a decision that places no tile.
     */
    fun recordDecision(
        context: LayoutCompilerContext,
        state: BrandPageReferralTileState?,
        carouselTiles: List<Tile>,
        xLargeVisibleTileCount: Int,
    ) {
        val type = state?.let(::classify) ?: return
        val serverSlot = if (type == ReferralTileDecision.SERVED) {
            carouselTiles.indexOfFirst { it.referralPromptTile != null }.takeIf { it >= 0 } ?: return
        } else {
            null
        }
        val served = state.decision as? ReferralTileServingDecision.Served
        val withheld = state.decision as? ReferralTileServingDecision.Withheld
        val event = ReferralTileDecisionEvent(
            decision = type,
            requestId = context.requestId,
            arm = state.arm,
            ineligibleReason = withheld?.reason?.takeIf { type == ReferralTileDecision.WITHHELD_INELIGIBLE },
            suppressedReason = withheld?.suppressedReason,
            row = served?.candidate?.row ?: withheld?.topRow,
            inputRequired = served?.candidate?.inputRequired,
            viewWindow = served?.viewWindow ?: withheld?.viewWindow,
        )
        val missingField = event.missingField()
        if (missingField != null) {
            slowLogger.warn(
                INCOMPLETE_EVENT_LOG_KEY,
                { "R2B referral tile decision event is missing a required field" },
                { CustomLogDetails.metadata("decision" to type.eventName, "missingField" to missingField) },
            )
            return
        }
        val brandTokens = carouselTiles.mapNotNull {
            it.brandTile?.brand?.token ?: it.immersiveBrandTile?.brandInfo?.brandToken
        }
        referralTileDecisionRecorder.record(
            sessionData = context.sessionData,
            event = event,
            slot = serverSlot ?: lastVisibleSlot(
                viewport = WebClientSize.XLARGE_DESKTOP,
                visibleTileCount = xLargeVisibleTileCount,
                brandCount = brandTokens.size,
            ),
            brandTokens = brandTokens,
        )
    }

    private fun lastVisibleSlot(viewport: WebClientSize, visibleTileCount: Int, brandCount: Int): Int {
        val minimumSlot = if (viewport == WebClientSize.MOBILE) MOBILE_MINIMUM_SLOT else 0
        return (visibleTileCount - 1).coerceAtLeast(minimumSlot).coerceAtMost(brandCount)
    }

    private fun classify(state: BrandPageReferralTileState): ReferralTileDecision {
        val decision = state.decision
        return when {
            !decision.eligibleForAssignment -> ReferralTileDecision.WITHHELD_INELIGIBLE
            state.arm != R2BOneClickReferralTileArm.TREATMENT -> ReferralTileDecision.WITHHELD_CONTROL
            decision is ReferralTileServingDecision.Served -> ReferralTileDecision.SERVED
            else -> ReferralTileDecision.WITHHELD_SUPPRESSED
        }
    }

    companion object {
        /**
         * Whole tiles per slide on each web viewport for the standard brand carousel BYML uses on the web, each
         * viewport inheriting the next smaller one's count when unset. The Slate shape takes its items per view from
         * the same style.
         */
        val BYML_VISIBLE_TILE_COUNTS: List<Pair<WebClientSize, Int>> =
            visibleTileCounts(RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE)

        fun visibleTileCounts(style: SDUICarouselComponentFactory.StyleSpec): List<Pair<WebClientSize, Int>> {
            val itemsPerView = checkNotNull(LegacyCarouselStyleSlateConverter.toSlateItemsPerView(style))
            val mobile = checkNotNull(itemsPerView.mobileAndAbove)
            val tablet = itemsPerView.tabletAndAbove ?: mobile
            val desktop = itemsPerView.desktopAndAbove ?: tablet
            val xLarge = itemsPerView.xLargeAndAbove ?: desktop
            return listOf(
                WebClientSize.MOBILE to mobile,
                WebClientSize.TABLET to tablet,
                WebClientSize.DESKTOP to desktop,
                WebClientSize.XLARGE_DESKTOP to xLarge,
            )
        }
    }
}
