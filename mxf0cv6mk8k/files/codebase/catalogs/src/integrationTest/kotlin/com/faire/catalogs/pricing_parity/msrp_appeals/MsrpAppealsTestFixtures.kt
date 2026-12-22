package com.faire.catalogs.pricing_parity.msrp_appeals
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/** Shared DB setup helpers for MSRP appeals integration tests. */
@Singleton
internal class MsrpAppealsTestFixtures @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory,
    private val feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory,
    private val pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper,
    private val appealFactory: DbCatalogMsrpViolationAppeal.Factory,
) {
    /** Creates a feedback record and a linked appeal for [brandToken]. */
    fun seedAppeal(brandToken: Token<BRAND>): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val feedbackToken = transactor.callPrimary { session ->
            feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
            ).token
        }
        return seedAppeal(brandToken = brandToken, feedbackToken = feedbackToken)
    }

    /** Creates an appeal for [brandToken] linked to an existing [feedbackToken]. */
    fun seedAppeal(
        brandToken: Token<BRAND>,
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        return transactor.callPrimary { session ->
            appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedbackToken,
            ).token
        }
    }

    /** Records [decision] on [appealToken], as the apply / submit decision job would. */
    fun decideAppeal(
        appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        decision: CatalogMsrpAppealDecision,
    ) {
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByToken(session, appealToken).setDecision(
                session = session,
                decision = decision,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                decidedAt = clock.currentDateTime(),
            )
        }
    }

    /**
     * Creates [count] product-option-price rows for [brandToken] with the given [status] and
     * returns their tokens.
     */
    fun seedPriceRows(
        brandToken: Token<BRAND>,
        count: Int,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.APPEALED,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        isEgregious: Boolean? = null,
        productToken: Token<PRODUCT> = Token.generate(),
        readyForActionsAt: DateTime? = null,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = status,
            count = count,
            productToken = productToken,
            source = source,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
        )
    }

    /** Links [priceTokens] to [feedbackToken] via feedback-issue rows. */
    fun seedFeedbackIssues(
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        priceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        isSelectedForReview: Boolean? = null,
    ) {
        transactor.callPrimary { session ->
            for (priceToken in priceTokens) {
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = feedbackToken,
                    productUniverseProductOptionPriceToken = priceToken,
                    isSelectedForReview = isSelectedForReview,
                )
            }
        }
    }

    /**
     * Creates a feedback record linked to [priceTokens] via feedback-issue rows, then creates an
     * appeal for [brandToken]. All writes run in a single transaction. Returns the appeal token.
     *
     * Issues whose price token is in [selectedForReviewPriceTokens] are marked selected for review;
     * the rest are marked not selected. Each issue is given the product URL mapped to its price
     * token in [productUrlByPriceToken], if any. [textReason] is set on the feedback.
     */
    fun seedAppealWithFeedbackAndIssues(
        brandToken: Token<BRAND>,
        priceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        reasons: List<CatalogMispricingResolutionReason> = listOf(),
        selectedForReviewPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> = listOf(),
        textReason: String? = null,
        productUrlByPriceToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String> = mapOf(),
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val selectedForReviewPriceTokenSet = selectedForReviewPriceTokens.toSet()
        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
                reasons = reasons.takeIf { it.isNotEmpty() },
                textReason = textReason,
            )
            for (priceToken in priceTokens) {
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = feedback.token,
                    productUniverseProductOptionPriceToken = priceToken,
                    productUrl = productUrlByPriceToken[priceToken],
                    isSelectedForReview = priceToken in selectedForReviewPriceTokenSet,
                )
            }
            appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedback.token,
            ).token
        }
    }
}
