package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.TemporaryWSPCoolDownChecker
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
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private val OPEN_ISSUE_STATUSES = setOf(
    ProductUniverseProductOptionPriceStatus.PENDING,
    ProductUniverseProductOptionPriceStatus.APPEALED,
)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-03-18")
internal class ReopenWspGateInvalidatedPricesBackfill @Inject constructor(
    private val clock: Clock,
    private val temporaryWSPCoolDownChecker: TemporaryWSPCoolDownChecker,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProductUniverseProductOptionPrice,
    PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE,
    ReopenWspGateInvalidatedPricesBackfill.Params,
    >() {

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogProductUniverseProductOptionPrice,
        dryRun: Boolean,
    ) = Unit

    override fun backfill(
        session: WriteSession,
        entity: DbCatalogProductUniverseProductOptionPrice,
        dryRun: Boolean,
        parameters: Params,
    ) {
        val previousReviewStatus = entity.reviewStatus
        if (entity.status != ProductUniverseProductOptionPriceStatus.INVALID ||
            previousReviewStatus !=
            ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE
        ) {
            logger.info(
                "msrp_issue_reopen_skipped_no_longer_eligible",
                mapOf(
                    "priceToken" to entity.token.id,
                    "brandToken" to entity.brandToken.id,
                    "status" to entity.status.name,
                    "reviewStatus" to (previousReviewStatus?.name ?: "null"),
                ),
            )
            return
        }

        if (temporaryWSPCoolDownChecker.isInCoolDown(entity.brandToken)) {
            logger.info(
                "msrp_issue_reopen_skipped_wsp_cool_down",
                mapOf(
                    "priceToken" to entity.token.id,
                    "brandToken" to entity.brandToken.id,
                ),
            )
            return
        }

        if (parameters.skipOptionsWithOpenIssue &&
            ProductUniverseProductOptionPriceQueries.existsByProductOptionTokenAndStatuses(
                session = session,
                productOptionToken = entity.productOptionToken,
                statuses = OPEN_ISSUE_STATUSES,
            )
        ) {
            logger.info(
                "msrp_issue_reopen_skipped_open_issue",
                mapOf(
                    "priceToken" to entity.token.id,
                    "brandToken" to entity.brandToken.id,
                    "productOptionToken" to entity.productOptionToken.id,
                ),
            )
            return
        }

        if (dryRun) {
            logger.info(
                "ReopenWspGateInvalidatedPricesBackfill dry run: would reopen",
                mapOf(
                    "priceToken" to entity.token.id,
                    "brandToken" to entity.brandToken.id,
                    "previousReviewStatus" to previousReviewStatus.name,
                ),
            )
            return
        }

        entity.updateFieldsFromBackfill(
            session = session,
            clock = clock,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            clearReviewStatus = true,
        )
        logger.info(
            "msrp_issue_reopened_after_wsp_gate",
            mapOf(
                "priceToken" to entity.token.id,
                "brandToken" to entity.brandToken.id,
                "previousReviewStatus" to previousReviewStatus.name,
            ),
        )
    }

    override fun criteria(
        session: ReadSession,
        parameters: Params,
    ): EntityYawnQueryBuilder<DbCatalogProductUniverseProductOptionPrice, *> {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.status, ProductUniverseProductOptionPriceStatus.INVALID)
            addEq(
                prices.reviewStatus,
                ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
            )
            addIn(prices.brandToken, parameters.parsedBrandTokens)
            parameters.parsedSource?.let { addEq(prices.source, it) }
            parameters.parsedInvalidatedOnOrAfter?.let { addGe(prices.statusChangedAt, it) }
            parameters.parsedInvalidatedBefore?.let { addLt(prices.statusChangedAt, it) }
        }
    }

    data class Params(
        @Description("Comma-separated list of brand tokens to restrict the backfill to")
        val brandTokens: String,
        @Description("Optional source to match: BRAND_WEBSITE, SHOPIFY_INTEGRATION, or AMAZON")
        val source: String? = null,
        @Description("Optional inclusive ISO-8601 lower bound on status_changed_at")
        val invalidatedOnOrAfter: String? = null,
        @Description("Optional exclusive ISO-8601 upper bound on status_changed_at")
        val invalidatedBefore: String? = null,
        @Description("Skip options that already have an open issue")
        val skipOptionsWithOpenIssue: Boolean = true,
    ) {
        val parsedBrandTokens: Set<Token<BRAND>> by lazy {
            val tokens = brandTokens
                .split(",")
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapToSet { it.toValidatedToken<BRAND>() }
            requireRequest(tokens.isNotEmpty()) { "brandTokens parameter cannot be empty" }
            tokens
        }

        val parsedSource: ProductUniverseProductOptionPriceSource? by lazy {
            source?.takeIf { it.isNotBlank() }?.let(ProductUniverseProductOptionPriceSource::valueOf)
        }

        val parsedInvalidatedOnOrAfter: DateTime? by lazy {
            invalidatedOnOrAfter?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }

        val parsedInvalidatedBefore: DateTime? by lazy {
            invalidatedBefore?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }
    }
}
