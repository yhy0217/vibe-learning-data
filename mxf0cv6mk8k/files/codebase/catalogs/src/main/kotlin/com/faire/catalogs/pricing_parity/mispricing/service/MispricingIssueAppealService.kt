package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.ApiException.Companion.conflict
import com.faire.api.ApiException.Companion.forbidden
import com.faire.brand.catalog.client.InternalBrandCatalogFlagServiceApi
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.catalogs.pricing_parity.mispricing.metrics.AppealAllMispricingIssuesRowsProcessedMetric
import com.faire.catalogs.pricing_parity.mispricing.metrics.MsrpAppealDecisionRowsProcessedMetric
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousPricesForReviewSampler.PriceCandidate
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpAppealOptionOutcomeResolver.isBrandAppealUpheld
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrow
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.admin.AdminComment
import com.faire.proto.brand.catalog.CreateBrandCatalogTrustAndSafetyFlagRequest
import com.faire.proto.data.BrandCatalogFlagRequest
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesResponse
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val OPEN_ISSUE_PAGE_SIZE = 500

private const val FOR_UPDATE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingIssueAppealService @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory,
    private val feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory,
    private val appealFactory: DbCatalogMsrpViolationAppeal.Factory,
    private val feedbackValidator: MispricingEgregiousRejectFeedbackValidator,
    private val egregiousPricingAlertBannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
    private val internalBrandCatalogFlagServiceApi: InternalBrandCatalogFlagServiceApi,
) {
    fun appealAll(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        reasons: List<MispricingFeedbackReason>,
        textReason: String?,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
    ): AppealAllMispricingIssuesResponse {
        if (!settings.get(brandToken, MSRP_BRAND_LEVEL_APPEALS_260921)) {
            throw forbidden(message = "Brand-level appeals are not enabled for this brand")
        }

        feedbackValidator.validateRequiredFields(
            reasons = reasons,
            textReason = textReason,
            productUrlByToken = productUrlByToken,
        )

        val resolvedReasons = reasons.mapNotNull { CatalogMispricingResolutionReason.from(it) }

        val appealedIssues = try {
            transactor.callPrimary { session ->
                if (MsrpViolationAppealQueries.hasOpenAppeal(session, brandToken)) {
                    throw conflict(message = OPEN_APPEAL_CONFLICT_MESSAGE)
                }

                val appealedIssues = msrpMispricingIssueService.appealForBrand(
                    session = session,
                    brandToken = brandToken,
                )

                val feedback = feedbackFactory.create(
                    session = session,
                    brandToken = brandToken,
                    userToken = userToken,
                    reasons = resolvedReasons.takeIf { it.isNotEmpty() },
                    textReason = textReason,
                )
                appealFactory.create(
                    session = session,
                    brandToken = brandToken,
                    mispricingResolutionFeedbackToken = feedback.token,
                )
                linkFeedbackToAppealedIssues(
                    session = session,
                    feedback = feedback,
                    appealedIssues = appealedIssues,
                    productUrlByToken = productUrlByToken,
                )

                session.addPostCommitTask {
                    egregiousPricingAlertBannerEventPublisher.maybePublishHideIfNoActiveEgregiousAlert(brandToken)
                }
                appealedIssues
            }
        } catch (throwable: Throwable) {
            if (MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(throwable)) {
                throw conflict(message = OPEN_APPEAL_CONFLICT_MESSAGE)
            }
            throw throwable
        }

        AppealAllMispricingIssuesRowsProcessedMetric.record(appealedIssues.size)
        maybeFlagAppealTrustAndSafetyIssue(brandToken, appealedIssues.size)

        return AppealAllMispricingIssuesResponse(processedIssueCount = appealedIssues.size)
    }

    /**
     * Applies an Ops decision to every open (PENDING or APPEALED) OVERPRICED issue of the brand,
     * including non-egregious issues left PENDING at submission and issues flagged after it.
     * An upheld issue becomes REJECTED; a non-upheld APPEALED issue returns to PENDING; a non-upheld
     * PENDING issue is left PENDING and keeps enforcing.
     */

    fun decideAppealForBrand(
        appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        decision: CatalogMsrpAppealDecision,
        outcomesByPriceToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, MsrpAppealProductOptionOutcome>,
        decidedByUserToken: Token<USER>,
        adminComment: String?,
    ) {
        val transitionReason = "msrp_appeal_submit_${decision.name.lowercase()}"
        val transitionedCount = transactor.callPrimary { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
            if (dbAppeal.decision != null) {
                throw conflict(
                    message = "Appeal already has decision set to ${dbAppeal.decision}",
                    entityToken = appealToken,
                )
            }

            val openIssueTokens = ProductUniverseProductOptionPriceQueries.findOpenIssueTokensByBrandToken(
                session = session,
                brandToken = dbAppeal.brandToken,
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
                pageSize = OPEN_ISSUE_PAGE_SIZE,
            )
            var transitioned = 0
            for (chunk in openIssueTokens.chunked(FOR_UPDATE_CHUNK_SIZE)) {
                for (issue in ProductUniverseProductOptionPriceQueries.findByTokensForUpdate(session, chunk)) {
                    val applied = applyDecisionToIssue(
                        session = session,
                        issue = issue,
                        brandAppealUpheld = isBrandAppealUpheld(outcomesByPriceToken[issue.token], decision),
                        transitionReason = transitionReason,
                    )
                    if (applied) transitioned++
                }
            }

            dbAppeal.setDecision(
                session = session,
                decision = decision,
                decidedByUserToken = decidedByUserToken,
                adminComment = adminComment,
                decidedAt = clock.currentDateTime(),
            )
            transitioned
        }
        MsrpAppealDecisionRowsProcessedMetric.record(transitionedCount)
    }

    private fun applyDecisionToIssue(
        session: WriteSession,
        issue: DbCatalogProductUniverseProductOptionPrice,
        brandAppealUpheld: Boolean,
        transitionReason: String,
    ): Boolean {
        when (issue.status) {
            APPEALED -> if (brandAppealUpheld) {
                msrpMispricingIssueService.reject(issue.token, transitionReason, session)
            } else {
                msrpMispricingIssueService.reopenToPending(issue.token, transitionReason, session)
            }
            PENDING -> if (brandAppealUpheld) {
                msrpMispricingIssueService.reject(issue.token, transitionReason, session)
            } else {
                return false
            }
            else -> return false
        }
        return true
    }

    private fun linkFeedbackToAppealedIssues(
        session: WriteSession,
        feedback: DbCatalogMispricingResolutionFeedback,
        appealedIssues: List<DbCatalogProductUniverseProductOptionPrice>,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
    ) {
        val selectedForReviewTokens = EgregiousPricesForReviewSampler.sample(
            candidates = appealedIssues.map { PriceCandidate(priceToken = it.token, productToken = it.productToken) },
            limit = settings.get(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT),
            priceTokensWithUrl = productUrlByToken.keys,
        ).toSet()

        for (issue in appealedIssues) {
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedback.token,
                productUniverseProductOptionPriceToken = issue.token,
                productUrl = productUrlByToken[issue.token],
                isSelectedForReview = issue.token in selectedForReviewTokens,
            )
        }
    }

    private fun maybeFlagAppealTrustAndSafetyIssue(brandToken: Token<BRAND>, appealedPriceViolationCount: Int) {
        try {
            flagAppealTrustAndSafetyIssue(brandToken, appealedPriceViolationCount)
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to flag trust and safety issue for applied MSRP brand-level appeal",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken,
                    "appealedPriceViolationCount" to appealedPriceViolationCount,
                ),
            )
        }
    }

    private fun flagAppealTrustAndSafetyIssue(brandToken: Token<BRAND>, appealedPriceViolationCount: Int) {
        internalBrandCatalogFlagServiceApi.flagTrustAndSafetyIssue(
            CreateBrandCatalogTrustAndSafetyFlagRequest(
                brandToken = brandToken.id,
                flagReason = BrandCatalogFlagRequest.Reason.MSRP_APPEAL,
                flagComment = "#msrp_enforcement_appeal",
                adminCommentReason = AdminComment.Reason.PRICING_PARITY_VIOLATION,
                adminComment = "#msrp_enforcement_appeal with $appealedPriceViolationCount " +
                    "appealed price ${if (appealedPriceViolationCount == 1) "violation" else "violations"}.",
            ),
        ).safeExecuteOrThrow {
            RuntimeException("Failed to flag trust and safety issue for MSRP pricing appeal by brand $brandToken")
        }
    }

    companion object {
        internal const val OPEN_APPEAL_CONFLICT_MESSAGE = "Brand already has an undecided appeal"
    }
}
