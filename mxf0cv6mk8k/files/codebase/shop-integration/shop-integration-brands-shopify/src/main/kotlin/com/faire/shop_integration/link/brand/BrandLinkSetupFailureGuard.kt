package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSetupStage.COMPLETED
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState

/**
 * Decides whether a *dead-lettered* setup message may still mark a brand link `FAILED`.
 *
 * A dead-lettered message cannot prove it owns the setup it is failing: SQS keeps the same
 * `MessageId` across redeliveries, so the message that dead-letters on the last attempt is the
 * same message that started the run that may still be executing. `ShopifySalesChannelBrandSetupJobHandler`
 * therefore infers ownership from the setup lock, and this predicate closes the remaining gap
 * between that (non-atomic) lock check and the write.
 *
 * This guard is deliberately NOT applied to the in-process failure path, which holds the lock and
 * is the owning run — see [BrandLinkSetupService.markInitialSetupFailed].
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandLinkSetupFailureGuard {
    /**
     * True when [linkState]/[setupStage] still permit a transition to `FAILED`.
     *
     * A link that already reached `LINKED` or `COMPLETED` finished its setup, so failing it would
     * discard work that succeeded and show the brand a Retry button for a completed import.
     */
    fun canMarkSetupFailed(
        linkState: BrandLinkState,
        setupStage: BrandLinkSetupStage,
    ): Boolean = linkState != BrandLinkState.LINKED && setupStage != COMPLETED
}
