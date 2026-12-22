package com.faire.catalogs.pricing_parity.msrp_appeals

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_appeals.jobs.SubmitMsrpAppealJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SubmitMsrpAppealJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var handler: SubmitMsrpAppealJobHandler

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Test
    fun `an ACCEPTED option (brand's appeal upheld) has its violation rejected, even if the overall decision is REJECTED`() {
        val brandToken = Token.generate<BRAND>()
        val acceptedOptionToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = listOf(acceptedOptionToken))

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                optionResolutions = mapOf(acceptedOptionToken to MsrpAppealProductOptionOutcome.ACCEPTED),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, acceptedOptionToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
        }
    }

    @Test
    fun `a REJECTED option (brand's appeal denied) has its violation reopened, even if the overall decision is APPROVED`() {
        val brandToken = Token.generate<BRAND>()
        val rejectedOptionToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = listOf(rejectedOptionToken))

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.APPROVED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                optionResolutions = mapOf(rejectedOptionToken to MsrpAppealProductOptionOutcome.REJECTED),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, rejectedOptionToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `an unreviewed appealed option inherits an APPROVED decision and has its violation rejected`() {
        val brandToken = Token.generate<BRAND>()
        val unreviewedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = listOf(unreviewedToken))

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.APPROVED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                optionResolutions = mapOf(),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, unreviewedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
        }
    }

    @Test
    fun `an unreviewed option inherits a REJECTED decision and has its violation reopened`() {
        val brandToken = Token.generate<BRAND>()
        val unreviewedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = listOf(unreviewedToken))

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                optionResolutions = mapOf(),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, unreviewedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `mixed outcomes are applied per-option and the overall decision is recorded`() {
        val brandToken = Token.generate<BRAND>()
        val decidedByUserToken = Token.generate<USER>()
        val acceptedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val rejectedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val inheritedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val priceTokens = listOf(acceptedToken, rejectedToken, inheritedToken)

        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = priceTokens)

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = decidedByUserToken,
                adminComment = "Partially upheld",
                optionResolutions = mapOf(
                    acceptedToken to MsrpAppealProductOptionOutcome.ACCEPTED,
                    rejectedToken to MsrpAppealProductOptionOutcome.REJECTED,
                ),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, acceptedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, rejectedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, inheritedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
            assertThat(dbAppeal.decision).isEqualTo(CatalogMsrpAppealDecision.REJECTED)
            assertThat(dbAppeal.decidedByUserToken).isEqualTo(decidedByUserToken)
            assertThat(dbAppeal.adminNote).isEqualTo("Partially upheld")
            assertThat(dbAppeal.decidedAt).isNotNull()
        }
    }

    @Test
    fun `a price no longer in the APPEALED state is left untouched`() {
        val brandToken = Token.generate<BRAND>()
        val resolvedToken = createPrice(brandToken, ProductUniverseProductOptionPriceStatus.RESOLVED)
        val appealToken = seedAppealForPrices(brandToken = brandToken, priceTokens = listOf(resolvedToken))

        handler.handle(
            SubmitMsrpAppealJob(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.APPROVED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                optionResolutions = mapOf(resolvedToken to MsrpAppealProductOptionOutcome.REJECTED),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, resolvedToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }
    }

    private fun seedAppealForPrices(
        brandToken: Token<BRAND>,
        priceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
            )
            for (priceToken in priceTokens) {
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = feedback.token,
                    productUniverseProductOptionPriceToken = priceToken,
                )
            }
            appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedback.token,
            ).token
        }
    }

    private fun createPrice(
        brandToken: Token<BRAND>,
        status: ProductUniverseProductOptionPriceStatus,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = status,
                isEgregious = null,
            ).token
        }
    }
}
