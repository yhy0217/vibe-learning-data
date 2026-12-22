package com.faire.layout.brand_page.referral_tile

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.brand_page.BrandPageBrandsYouMayLikeSduiRecommender
import com.faire.layout.brand_page.BrandPageCarouselGate
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement.Platform
import com.faire.referrals.r2b.R2BOneClickReferralTileGate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.util.concurrent.CancellationException

private const val SERVING_FAILED_LOG_KEY = "r2b-byml-referral-tile-serving-failed"
private const val NODE_TIMEOUT_MARGIN_MILLIS = 200L

internal object ReferralTileServingFailureLogger {
    private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.R2B_REFERRALS))

    fun warn(failure: Throwable, metadataSupplier: () -> Map<String, Any> = { mapOf() }) {
        slowLogger.warn(SERVING_FAILED_LOG_KEY, failure, { "R2B referral tile serving failed" }, metadataSupplier)
    }

    fun clearThrottlers() {
        slowLogger.clearThrottlers()
    }
}

data class BrandPageReferralTileServing(val state: BrandPageReferralTileState?) {
    companion object {
        val NONE = BrandPageReferralTileServing(state = null)
    }
}

fun Result<BrandPageReferralTileServing>.stateOrNull(): BrandPageReferralTileState? = getOrElse { failure ->
    if (failure !is CancellationException) {
        ReferralTileServingFailureLogger.warn(failure)
    }
    null
}?.state

@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
class BrandPageReferralTileProducer @Inject internal constructor(
    private val r2bOneClickReferralTileGate: R2BOneClickReferralTileGate,
    private val referralTileCandidateClient: ReferralTileCandidateClient,
    configVars: ConfigVars,
) : Producer {
    override val timeout: Duration? = Duration.ofMillis(
        configVars.getLong(BackendConfigKey.REFERRAL_CANDIDATE_SERVING_CLIENT_TIMEOUT_MILLIS) +
            NODE_TIMEOUT_MARGIN_MILLIS,
    )

    @Produces
    fun produces(context: LayoutCompilerContext, carouselGate: BrandPageCarouselGate): BrandPageReferralTileServing {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
            ?: return BrandPageReferralTileServing.NONE
        if (!r2bOneClickReferralTileGate.isEnabled(retailerSessionData.retailerToken)) {
            return BrandPageReferralTileServing.NONE
        }
        if (!bymlRendersOnThisPage(context, carouselGate)) return BrandPageReferralTileServing.NONE

        val userToken = retailerSessionData.userToken ?: return BrandPageReferralTileServing.NONE
        val decision = try {
            referralTileCandidateClient.selectTopOne(retailerSessionData.retailerToken, userToken)
        } catch (_: ReferralTileRpcCanceledException) {
            null
        } catch (e: Exception) {
            ReferralTileServingFailureLogger.warn(e) {
                CustomLogDetails.metadata("retailerToken" to retailerSessionData.retailerToken.id)
            }
            null
        } ?: return BrandPageReferralTileServing.NONE
        val arm = if (decision.eligibleForAssignment) r2bOneClickReferralTileGate.arm(retailerSessionData) else null
        return BrandPageReferralTileServing(
            BrandPageReferralTileState(retailerSessionData = retailerSessionData, decision = decision, arm = arm),
        )
    }

    private fun bymlRendersOnThisPage(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): Boolean {
        if (context.convertToLegacyLayoutElementComponents) return false
        // Per-viewport copies are web-only; the native app doesn't render the tile.
        if (context.platform == Platform.APP) return false
        return carouselGate.shouldRenderCarousel(context, BrandPageBrandsYouMayLikeSduiRecommender::class)
    }
}
