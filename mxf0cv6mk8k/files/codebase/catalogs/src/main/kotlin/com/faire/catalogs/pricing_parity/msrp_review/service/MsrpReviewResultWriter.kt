package com.faire.catalogs.pricing_parity.msrp_review.service

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries.ReviewedItemOptionWithPrices
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val WRITEBACK_CHUNK_SIZE = 500

private const val MSRP_REVIEW_VERDICT_REASON = "msrp_review_verdict"

private const val RETAIL_PRICE_ALREADY_CONFORMS_REASON = "msrp_review_verdict_retail_price_already_conforms"

/**
 * Writes completed MSRP review verdicts back to product-universe price rows and advances the audit
 * to [MsrpReviewAuditState.READY_FOR_BRAND].
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewResultWriter @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val retailPriceFetcher: ProductOptionRetailPriceFetcher,
    private val msrpReviewOutputResolver: MsrpReviewOutputResolver,
    private val resolutionHelper: ProductUniverseProductOptionPriceResolutionHelper,
) {
    fun writeBackReviewedAudit(auditToken: Token<MSRP_REVIEW_AUDIT>) {
        transactor.callPrimary { session ->
            val dbAudit = MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken) ?: return@callPrimary
            if (
                dbAudit.isPaused ||
                dbAudit.state != MsrpReviewAuditState.REVIEWS_COMPLETED ||
                dbAudit.readyForBrandAt != null
            ) {
                return@callPrimary
            }

            val reviewedItems = MsrpReviewItemQueries.findReviewedItemOptionsWithPricesByAudit(
                session = session,
                auditToken = auditToken,
            )

            for (chunk in reviewedItems.chunked(WRITEBACK_CHUNK_SIZE)) {
                val priceTokens = chunk.map { it.productUniversePriceToken }
                val dbPricesByToken = ProductUniverseProductOptionPriceQueries
                    .findByTokensForUpdate(session, priceTokens)
                    .associateBy { it.token }

                val optionTokensForChunk = dbPricesByToken.values.mapToSet { it.productOptionToken }
                val retailPriceByOptionToken = retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
                    session = session,
                    productOptionTokens = optionTokensForChunk,
                )

                for (reviewItem in chunk) {
                    val dbPrice = dbPricesByToken[reviewItem.productUniversePriceToken]
                        ?: error(
                            "Reviewed MSRP item is missing product universe price row " +
                                "${reviewItem.productUniversePriceToken.id}",
                        )
                    if (dbPrice.status != ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED) {
                        logger.warn(
                            "msrp_review_output_skipped_non_review_required_price",
                            mapOf(
                                "auditToken" to auditToken.id,
                                "priceToken" to dbPrice.token.id,
                                "status" to dbPrice.status.name,
                            ),
                        )
                        continue
                    }
                    writeBackReviewedPriceAsProductUniversePrice(
                        session = session,
                        dbPrice = dbPrice,
                        reviewItem = reviewItem,
                        faireRetailPrice = retailPriceByOptionToken[dbPrice.productOptionToken],
                    )
                }
            }

            dbAudit.transitionState(session, MsrpReviewAuditState.READY_FOR_BRAND)
            dbAudit.readyForBrandAt = clock.currentDateTime()
            session.update(dbAudit)
        }
    }

    private fun writeBackReviewedPriceAsProductUniversePrice(
        session: WriteSession,
        dbPrice: DbCatalogProductUniverseProductOptionPrice,
        reviewItem: ReviewedItemOptionWithPrices,
        faireRetailPrice: FaireMoney?,
    ) {
        val bypassStatus: MsrpReviewInitialReviewBypassStatus? = reviewItem.initialReviewBypassStatus
        val observedPrice = reviewItem.observedPrice
        val action = try {
            msrpReviewOutputResolver.resolveAction(
                noMatchReason = reviewItem.noMatchReason,
                noPriceReason = reviewItem.noPriceReason,
                observedPrice = observedPrice,
                observedCaseSize = reviewItem.observedCaseSize,
                rowReferenceMsrp = dbPrice.referenceMsrp,
                faireRetailPrice = faireRetailPrice,
                initialReviewBypassStatus = bypassStatus,
                brandMatchConfirmed = reviewItem.brandMatchConfirmed,
            )
        } catch (e: IllegalStateException) {
            logger.info(
                "msrp_review_output_skipped_missing_data",
                mapOf("priceToken" to dbPrice.token.id),
            )
            return
        } catch (e: IllegalArgumentException) {
            logger.info(
                "msrp_review_output_skipped_currency_mismatch",
                mapOf("priceToken" to dbPrice.token.id),
            )
            return
        }

        val reviewStatus = msrpReviewOutputResolver.resolveReviewStatus(
            noMatchReason = reviewItem.noMatchReason,
            noPriceReason = reviewItem.noPriceReason,
            observedPrice = observedPrice,
            observedCaseSize = reviewItem.observedCaseSize,
            rowReferenceMsrp = dbPrice.referenceMsrp,
            qaReviewCompleted = reviewItem.qaReviewCompletedAt != null,
            initialReviewBypassStatus = bypassStatus,
            brandMatchConfirmed = reviewItem.brandMatchConfirmed,
        )
        msrpMispricingIssueService.recordReviewOutcome(dbPrice.token, reviewStatus, session)

        when (action) {
            MsrpReviewOutputResolver.Action.MarkPending -> {
                msrpMispricingIssueService.reopenToPending(dbPrice.token, MSRP_REVIEW_VERDICT_REASON, session)
                if (resolutionHelper.isResolved(faireRetailPrice, dbPrice.referenceMsrp, dbPrice.issueType)) {
                    msrpMispricingIssueService.resolve(dbPrice.token, RETAIL_PRICE_ALREADY_CONFORMS_REASON, session)
                }
            }
            MsrpReviewOutputResolver.Action.MarkInvalid -> {
                msrpMispricingIssueService.markInvalid(dbPrice.token, MSRP_REVIEW_VERDICT_REASON, session)
            }
            is MsrpReviewOutputResolver.Action.InvalidateAndInsertCorrected -> {
                msrpMispricingIssueService.markInvalid(dbPrice.token, MSRP_REVIEW_VERDICT_REASON, session)
                insertCorrectedPrice(session, dbPrice, reviewItem, action.observedPrice, action.isEgregious)
            }
        }
    }

    private fun insertCorrectedPrice(
        session: WriteSession,
        dbPrice: DbCatalogProductUniverseProductOptionPrice,
        reviewItem: ReviewedItemOptionWithPrices,
        observedPrice: FaireMoney,
        isEgregious: Boolean,
    ) {
        val canonicalCrawlToken = dbPrice.canonicalCrawlToken
        if (canonicalCrawlToken == null) {
            logger.info(
                "msrp_review_output_skipped_corrected_insert_null_crawl_token",
                mapOf("priceToken" to dbPrice.token.id),
            )
            return
        }
        msrpMispricingIssueService.create(
            issue = MsrpMispricingIssue(
                brandToken = dbPrice.brandToken,
                productOptionToken = dbPrice.productOptionToken,
                productToken = dbPrice.productToken,
                referenceMsrpCents = checkNotNull(observedPrice.amountCents),
                currency = checkNotNull(observedPrice.currency),
                pageOptionToken = dbPrice.pageOptionToken,
                canonicalCrawlToken = "${canonicalCrawlToken}_agent_review_overwrite",
                capturedAt = latestReviewCompletedAt(reviewItem) ?: clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = null,
                isEgregious = isEgregious,
                sourceUrl = null,
                sellerRelationship = null,
                source = dbPrice.source,
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
                sourceProductOptionName = null,
            ),
            session = session,
            skipCooldownCheck = true,
        )
    }

    private fun latestReviewCompletedAt(reviewItem: ReviewedItemOptionWithPrices): DateTime? {
        val initialReviewCompletedAt = reviewItem.initialReviewCompletedAt
        val qaReviewCompletedAt = reviewItem.qaReviewCompletedAt
        return when {
            initialReviewCompletedAt == null -> qaReviewCompletedAt
            qaReviewCompletedAt == null -> initialReviewCompletedAt
            else -> maxOf(initialReviewCompletedAt, qaReviewCompletedAt)
        }
    }
}
