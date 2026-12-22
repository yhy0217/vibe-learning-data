package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.brand.catalog.client.InternalBrandCatalogFlagServiceApi
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.jobs.RejectProductUniverseProductOptionPricesJob
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousPricesForReviewSampler.PriceCandidate
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrow
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.admin.AdminComment
import com.faire.proto.brand.catalog.CreateBrandCatalogTrustAndSafetyFlagRequest
import com.faire.proto.data.BrandCatalogFlagRequest
import com.faire.proto.data.product.pricing.RejectMispricingIssueResponse
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 500

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RejectMispricingIssueService @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory,
    private val appealFactory: DbCatalogMsrpViolationAppeal.Factory,
    private val feedbackValidator: MispricingEgregiousRejectFeedbackValidator,
    private val internalBrandCatalogFlagServiceApi: InternalBrandCatalogFlagServiceApi,
) {
    fun reject(
        brandToken: Token<BRAND>,
        userToken: Token<USER>?,
        productUniverseProductOptionPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        reasons: List<MispricingFeedbackReason>,
        textReason: String?,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
    ): RejectMispricingIssueResponse {
        val uniqueTokens = productUniverseProductOptionPriceTokens.distinct()
        val chunks = uniqueTokens.chunked(CHUNK_SIZE)
        val isEgregiousPricingEnforced = settings.get(brandToken, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525)
        val isBrandLevelAppealsEnabled = settings.get(brandToken, MSRP_BRAND_LEVEL_APPEALS_260921)

        val egregiousPriceCandidates = transactor.callReplicaReadOnly { session ->
            chunks.flatMap { chunk ->
                val dbPendingPrices = ProductUniverseProductOptionPriceQueries.findPendingByBrandAndTokens(
                    session = session,
                    brandToken = brandToken,
                    productUniverseProductOptionPriceTokens = chunk,
                )
                if (dbPendingPrices.size != chunk.size) {
                    throw notFound(
                        message = "One or more product_universe_product_option_price_tokens were not found as " +
                            "pending mispricing issues for this brand.",
                    )
                }
                if (isBrandLevelAppealsEnabled) {
                    requireRequest(dbPendingPrices.none { it.isEgregious == true }) {
                        "Cannot reject Required issues"
                    }
                }
                if (isEgregiousPricingEnforced) {
                    dbPendingPrices
                        .filter { it.isEgregious == true }
                        .map { PriceCandidate(priceToken = it.token, productToken = it.productToken) }
                } else {
                    listOf()
                }
            }
        }

        val (feedbackToken, appealToken) = maybeCreateFeedbackAndAppeal(
            brandToken = brandToken,
            userToken = userToken,
            reasons = reasons,
            textReason = textReason,
            productUrlByToken = productUrlByToken,
            isEgregiousPricingEnforced = isEgregiousPricingEnforced,
            egregiousPriceCandidates = egregiousPriceCandidates,
        )

        val selectedPriceTokensForReview = if (appealToken != null) {
            sampleEgregiousPricesForReview(egregiousPriceCandidates, productUrlByToken)
        } else {
            setOf()
        }

        jobPublisher.publishInBatch(
            chunks.map { chunk ->
                val chunkTokens = chunk.toSet()
                RejectProductUniverseProductOptionPricesJob(
                    brandToken = brandToken,
                    productUniverseProductOptionPriceTokens = chunk,
                    mispricingResolutionFeedbackToken = feedbackToken,
                    feedbackProductUrlByToken = if (feedbackToken == null) null else productUrlByToken.filterKeys { it in chunkTokens },
                    selectedForReviewTokens = selectedPriceTokensForReview.intersect(chunkTokens).ifEmpty { null },
                )
            },
        )

        return RejectMispricingIssueResponse()
    }

    private fun flagAppealTrustAndSafetyIssue(brandToken: Token<BRAND>, appealedPriceViolationCount: Int) {
        internalBrandCatalogFlagServiceApi.flagTrustAndSafetyIssue(
            CreateBrandCatalogTrustAndSafetyFlagRequest(
                brandToken = brandToken.id,
                flagReason = BrandCatalogFlagRequest.Reason.MSRP_APPEAL,
                flagComment = "#msrp_enforcement_appeal",
                adminCommentReason = AdminComment.Reason.PRICING_PARITY_VIOLATION,
                adminComment = "#msrp_enforcement_appeal with $appealedPriceViolationCount appealed price violations.",
            ),
        ).safeExecuteOrThrow { RuntimeException("Failed to flag trust and safety issue for MSRP pricing appeal by brand $brandToken") }
    }

    /**
     * Persists a feedback row and, when egregious prices are present, an appeal row in the same
     * transaction. Returns a pair of (feedbackToken, appealToken); appealToken is non-null only when
     * an egregious appeal was created.
     *
     * Returns (null, null) when enforcement is off, the caller has no user session, or — for
     * non-egregious rejections — no feedback content was submitted. When enforcement is on and
     * egregious prices are present, delegates required-field validation to
     * [MispricingEgregiousRejectFeedbackValidator], which throws [com.faire.api.ApiException] for
     * any missing required field.
     */
    private fun maybeCreateFeedbackAndAppeal(
        brandToken: Token<BRAND>,
        userToken: Token<USER>?,
        reasons: List<MispricingFeedbackReason>,
        textReason: String?,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
        isEgregiousPricingEnforced: Boolean,
        egregiousPriceCandidates: List<PriceCandidate>,
    ): Pair<Token<MISPRICING_RESOLUTION_FEEDBACK>?, Token<MSRP_REVIEW_AUDIT_APPEAL>?> {
        if (userToken == null || !isEgregiousPricingEnforced) {
            return null to null
        }

        val shouldCreateAppeal = egregiousPriceCandidates.isNotEmpty()

        val resolvedReasons = reasons
            .mapNotNull { CatalogMispricingResolutionReason.from(it) }
            .takeIf { it.isNotEmpty() }

        if (shouldCreateAppeal) {
            feedbackValidator.validateRequiredFields(
                reasons = reasons,
                textReason = textReason,
                productUrlByToken = productUrlByToken,
            )
        } else {
            val hasFeedback = resolvedReasons != null || !textReason.isNullOrBlank() || productUrlByToken.isNotEmpty()
            if (!hasFeedback) {
                return null to null
            }
        }

        if (shouldCreateAppeal) {
            flagAppealTrustAndSafetyIssue(brandToken, egregiousPriceCandidates.size)
        }

        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                reasons = resolvedReasons,
                textReason = textReason,
            )
            val appealToken = if (shouldCreateAppeal) {
                appealFactory.create(
                    session = session,
                    brandToken = brandToken,
                    mispricingResolutionFeedbackToken = feedback.token,
                ).token
            } else {
                null
            }
            feedback.token to appealToken
        }
    }

    /**
     * Samples candidates for agent review, with products that have at least one brand-provided URL
     * ordered before non-URL products. Delegates entirely to [EgregiousPricesForReviewSampler]
     * so that product diversity is enforced before URL preference is applied.
     */
    private fun sampleEgregiousPricesForReview(
        candidates: List<PriceCandidate>,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
    ): Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        if (candidates.isEmpty()) return setOf()

        val limit = settings.get(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT)
        return EgregiousPricesForReviewSampler.sample(
            candidates = candidates,
            limit = limit,
            priceTokensWithUrl = productUrlByToken.keys,
        ).toSet()
    }
}
