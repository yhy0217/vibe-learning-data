package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Force-marks [DbCatalogProductUniverseProductOptionPrice] rows matching a given
 * (issueType, source, brand tokens) combination as INVALID, via the
 * [DbCatalogProductUniverseProductOptionPrice.updateFieldsFromBackfill] escape hatch that bypasses
 * [ProductUniverseProductOptionPriceStatusStateMachine]. Intended for correcting a known-bad
 * ingestion batch regardless of where its rows currently sit in the review/appeal lifecycle.
 * Rows already INVALID are left untouched so reruns are idempotent.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-01-27")
internal class InvalidateProductUniverseProductOptionPricesBackfill @Inject constructor(
    private val clock: Clock,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProductUniverseProductOptionPrice,
    PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE,
    InvalidateProductUniverseProductOptionPricesBackfill.Params,
    >() {

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogProductUniverseProductOptionPrice,
        dryRun: Boolean,
    ) {
        if (dryRun) {
            logger.info(
                "InvalidateProductUniverseProductOptionPricesBackfill dry run: would mark price as invalid",
                mapOf(
                    "token" to entity.token.id,
                    "brandToken" to entity.brandToken.id,
                    "currentStatus" to entity.status.name,
                ),
            )
            return
        }
        entity.updateFieldsFromBackfill(
            session = session,
            clock = clock,
            status = ProductUniverseProductOptionPriceStatus.INVALID,
        )
        logger.info(
            "InvalidateProductUniverseProductOptionPricesBackfill: marked price as invalid",
            mapOf(
                "token" to entity.token.id,
                "brandToken" to entity.brandToken.id,
            ),
        )
    }

    override fun criteria(
        session: ReadSession,
        parameters: Params,
    ): EntityYawnQueryBuilder<DbCatalogProductUniverseProductOptionPrice, *> {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addIn(prices.brandToken, parameters.parsedBrandTokens)
            addEq(prices.source, parameters.parsedSource)
            addEq(prices.issueType, parameters.parsedIssueType)
            addNotEq(prices.status, ProductUniverseProductOptionPriceStatus.INVALID)
        }
    }

    data class Params(
        @Description("Issue type to match: OVERPRICED or UNDERPRICED")
        val issueType: String,
        @Description("Source to match: BRAND_WEBSITE, SHOPIFY_INTEGRATION, or AMAZON")
        val source: String,
        @Description("Comma-separated list of brand tokens to restrict the backfill to")
        val brandTokens: String,
    ) {
        // criteria() re-evaluates these on every batch-boundary lookup within a run, always against
        // the same immutable input, so they're cached rather than re-parsed/re-validated each time.
        val parsedIssueType: ProductUniverseProductOptionPriceIssueType by lazy {
            ProductUniverseProductOptionPriceIssueType.valueOf(issueType)
        }

        val parsedSource: ProductUniverseProductOptionPriceSource by lazy {
            ProductUniverseProductOptionPriceSource.valueOf(source)
        }

        val parsedBrandTokens: Set<Token<BRAND>> by lazy {
            requireRequest(brandTokens.isNotEmpty()) { "brandTokens parameter cannot be empty" }
            brandTokens
                .split(",")
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapToSet { it.toValidatedToken<BRAND>() }
        }
    }
}
