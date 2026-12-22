package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreorderClassifiedProductOptionPersistor @Inject constructor(
    private val classifiedProductOptionFactory: DbPreorderSyncClassifiedProductOption.Factory,
    private val clock: Clock,
) {
    /**
     * Records each option's classification: [PreorderClassificationStatus.DETECTED_PREORDER] for preorders and
     * [PreorderClassificationStatus.NOT_DETECTED_PREORDER] for options whose row exists but are no longer preorders.
     *
     * Returns the Faire options whose preorder fields should be pushed: options that became preorders (their row was
     * inserted or its status changed to [PreorderClassificationStatus.DETECTED_PREORDER]), and preorders whose fields
     * were never applied. Review-only rows are left out: a preorder in [reviewOnlyPosProductOptionIds] whose fields
     * were never applied. A row applied earlier is never review only, so it keeps its preorder fields after the brand
     * switches to review. With [includePreordersAlreadyOnFaire], preorders whose fields were already applied are
     * returned too, so that new Shopify dates reach them.
     *
     * @param reviewOnlyPosProductOptionIds the preorder options that must not get preorder fields unless they were
     *   already applied.
     * @param appliedPosProductOptionIds the preorder options whose Faire option was just created with preorder
     *   fields. Their rows record that the fields were applied.
     * @param includePreordersAlreadyOnFaire whether to also return preorders whose fields were already applied.
     */
    fun persistMatchedOptions(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbOptionPairs: List<Pair<DbFaireBrandProductOption, DbPosProductOption>>,
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
        reviewOnlyPosProductOptionIds: Set<Id<DbPosProductOption>>,
        appliedPosProductOptionIds: Set<Id<DbPosProductOption>>,
        includePreordersAlreadyOnFaire: Boolean = false,
    ): Set<Token<PRODUCT_OPTION>> {
        val now = clock.currentInstant()
        val optionTokensToPush = mutableSetOf<Token<PRODUCT_OPTION>>()
        val dbExistingPreorderProductOptions = PreorderSyncClassifiedProductOptionQueries
            .findByFaireProductOptionTokens(session, dbOptionPairs.map { (dbFaireOption, _) -> dbFaireOption.token })
            .associateBy { it.faireProductOptionToken }
        for ((dbFaireOption, dbPosOption) in dbOptionPairs) {
            val isPreorder = dbPosOption.id in preorderPosProductOptionIds
            val newStatus = if (isPreorder) {
                PreorderClassificationStatus.DETECTED_PREORDER
            } else {
                PreorderClassificationStatus.NOT_DETECTED_PREORDER
            }
            val isApplied = isPreorder && dbPosOption.id in appliedPosProductOptionIds
            val isReviewOnlyCandidate = dbPosOption.id in reviewOnlyPosProductOptionIds
            val dbExisting = dbExistingPreorderProductOptions[dbFaireOption.token]
            if (dbExisting == null) {
                if (isPreorder) {
                    classifiedProductOptionFactory.create(
                        session = session,
                        dbBrandLink = dbBrandLink,
                        posProductOptionId = dbPosOption.id,
                        faireProductToken = dbFaireOption.productToken,
                        faireProductOptionToken = dbFaireOption.token,
                        appliedToFaireProductAt = now.takeIf { isApplied },
                    )
                    if (!isReviewOnlyCandidate) {
                        optionTokensToPush += dbFaireOption.token
                    }
                }
                continue
            }
            // A row already exists for this Faire option, for example when catalogs replays a creation. Undelete or
            // soft-delete it to match this classification, and repoint it if the Faire option now maps to a different
            // POS option.
            // TODO(NEWO-621): decide whether a disagreeing classification should soft-delete the row, and what Faire
            // does when a classified preorder stops matching.
            // https://linear.app/faire/issue/NEWO-621
            val statusDisagreesWithClassification = dbExisting.status != newStatus
            val pointsAtDifferentPosOption = dbExisting.posProductOptionId != dbPosOption.id
            val becameApplied = isApplied && dbExisting.recordApplied(now)
            val isReviewOnly = isReviewOnlyCandidate && dbExisting.appliedToFaireProductAt == null
            val becomesPreorderOrIsUnapplied =
                !dbExisting.isDetectedPreorder || dbExisting.appliedToFaireProductAt == null
            if (isPreorder && !isReviewOnly && (becomesPreorderOrIsUnapplied || includePreordersAlreadyOnFaire)) {
                optionTokensToPush += dbFaireOption.token
            }
            if (statusDisagreesWithClassification || pointsAtDifferentPosOption || becameApplied) {
                dbExisting.updateStatus(newStatus)
                dbExisting.posProductOptionId = dbPosOption.id
                session.update(dbExisting)
            }
        }
        return optionTokensToPush
    }

    /**
     * Reads up to [batchSize] of the brand's classified options detected as preorders with an id above
     * [minIdExclusive] and marks the stale ones [PreorderClassificationStatus.PRODUCTS_UNMATCHED]: those whose Faire
     * option is no longer matched to an undeleted Shopify variant of an active product. A brand refresh never reaches
     * them, so they would otherwise stay detected as preorders after the variant or product is deleted, archived, set
     * to draft or unmatched.
     */
    fun markStaleClassifiedOptionsUnmatchedPage(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        minIdExclusive: Id<DbPreorderSyncClassifiedProductOption>,
        batchSize: Int,
    ): StaleClassifiedOptionsPage {
        val dbClassifiedOptions = PreorderSyncClassifiedProductOptionQueries.findDetectedPreordersByBrandLinkIdPage(
            session = session,
            brandLinkId = brandLinkId,
            minIdExclusive = minIdExclusive,
            batchSize = batchSize,
        )
        val liveMatchedFaireOptionTokens = PreorderSyncClassifiedProductOptionQueries
            .findFaireOptionTokensWithLiveMatches(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionTokens = dbClassifiedOptions.map { it.faireProductOptionToken },
            )
        val dbStaleClassifiedOptions = dbClassifiedOptions.filterNot {
            it.faireProductOptionToken in liveMatchedFaireOptionTokens
        }
        for (dbStaleClassifiedOption in dbStaleClassifiedOptions) {
            dbStaleClassifiedOption.updateStatus(PreorderClassificationStatus.PRODUCTS_UNMATCHED)
            session.update(dbStaleClassifiedOption)
        }
        return StaleClassifiedOptionsPage(
            maxReadId = dbClassifiedOptions.lastOrNull()?.id,
            markedUnmatchedCount = dbStaleClassifiedOptions.size,
        )
    }

    data class StaleClassifiedOptionsPage(
        val maxReadId: Id<DbPreorderSyncClassifiedProductOption>?,
        val markedUnmatchedCount: Int,
    )
}
