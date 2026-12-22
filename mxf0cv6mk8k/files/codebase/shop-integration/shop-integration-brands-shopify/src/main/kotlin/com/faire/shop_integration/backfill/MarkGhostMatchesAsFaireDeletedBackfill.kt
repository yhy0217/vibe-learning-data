package com.faire.shop_integration.backfill

import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnBackfill
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)

/**
 * One-shot remediation backfill for FD-339799.
 *
 * Brand product-option matches whose Faire option (or its product) was soft-deleted before
 * [com.faire.shop_integration.faire.brand.FaireBrandProductOptionEventConsumer] existed (added 2026-02) were left
 * stuck in [MatchStatus.MATCHED] ("ghost matches"): the match still points at a deleted Faire product, which blocks
 * the Shopify variant from re-importing and made the product-deleted handler retry indefinitely.
 *
 * Both replication paths now mark such matches [MatchStatus.DELETED_FROM_FAIRE] for new deletions (the event consumer
 * and [com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPuller] via
 * [com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher.maybeMarkMatchAsFaireDeleted]). This
 * backfill repairs the historical rows by recomputing their match status, reusing the exact same logic
 * ([DbBrandProductOptionMatch.recomputeMatchStatus]).
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@NeverNotify
internal class MarkGhostMatchesAsFaireDeletedBackfill @Inject constructor() :
    YawnBackfill<DbBrandProductOptionMatch>() {
    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbBrandProductOptionMatch, *> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireOption = join(matches.faire_product_option)
            val faireProduct = join(faireOption.product)
            addEq(matches.match_status, MatchStatus.MATCHED)
            addOr(
                YawnRestrictions.eq(faireOption.lifecycle_state2, Product.LifecycleState.SOFT_DELETED),
                YawnRestrictions.eq(faireProduct.lifecycle_state2, Product.LifecycleState.SOFT_DELETED),
            )
        }
    }

    override fun backfill(session: WriteSession, entity: DbBrandProductOptionMatch, dryRun: Boolean) {
        if (dryRun) {
            logger.info(
                "[dry-run] Would recompute ghost match",
                mapOf(
                    "matchId" to entity.id,
                    "faireProductOptionToken" to entity.faire_product_option.token,
                ),
            )
            return
        }

        val matchStatusChanged = entity.recomputeMatchStatus()
        if (matchStatusChanged) {
            session.update(entity)
            logger.info(
                "Recomputed ghost match status",
                mapOf(
                    "matchId" to entity.id,
                    "faireProductOptionToken" to entity.faire_product_option.token,
                    "newMatchStatus" to entity.match_status.name,
                ),
            )
        }
    }
}
