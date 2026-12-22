package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

/**
 * Decides what [BrandProductOptionMatcher] should do with a single automatically-detected SKU
 * match, given the state of any existing match row for that Faire option.
 *
 * This is intentionally conservative: an existing [MatchStatus.MATCHED] row is only ever updated
 * when the new candidate POS option is the one it is already pointing at (a no-op write). A
 * different candidate is reported as [Decision.SkipConflict] rather than silently overwriting a
 * match that may have been made or confirmed another way.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal object SkuMatchReconciliationResolver {
    sealed interface Decision {
        /** No match row exists yet for this Faire option; one should be created. */
        data object Create : Decision

        /** The existing match is [MatchStatus.IGNORED]; automatic matching must not touch it. */
        data object SkipIgnored : Decision

        /** The existing match is [MatchStatus.UNMATCHED]; it should transition to matched. */
        data object MatchUnmatched : Decision

        /**
         * The existing match is already [MatchStatus.MATCHED] to a different POS option than the
         * one the automatic algorithm just found; leave it alone to avoid breaking it.
         */
        data object SkipConflict : Decision

        /** The existing match is already [MatchStatus.MATCHED] to this exact POS option. */
        data object NoOp : Decision
    }

    fun resolve(
        existingMatchStatus: MatchStatus?,
        existingPosOptionId: Id<DbPosProductOption>?,
        newPosOptionId: Id<DbPosProductOption>,
    ): Decision {
        return when {
            existingMatchStatus == null -> Decision.Create
            existingMatchStatus == MatchStatus.IGNORED -> Decision.SkipIgnored
            existingMatchStatus == MatchStatus.UNMATCHED -> Decision.MatchUnmatched
            existingPosOptionId != newPosOptionId -> Decision.SkipConflict
            else -> Decision.NoOp
        }
    }
}
