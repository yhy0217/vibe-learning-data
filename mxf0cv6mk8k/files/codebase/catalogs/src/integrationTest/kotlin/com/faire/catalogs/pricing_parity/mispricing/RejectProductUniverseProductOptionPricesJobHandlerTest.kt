package com.faire.catalogs.pricing_parity.mispricing

import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.jobs.RejectProductUniverseProductOptionPricesJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.AlertBannerType.MSRP_EGREGIOUS_PRICING_ENFORCEMENT
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RejectProductUniverseProductOptionPricesJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var productUniverseProductOptionPriceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var jobHandler: RejectProductUniverseProductOptionPricesJobHandler

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `transitions all pending rows to rejected`() {
        val brandToken = Token.generate<BRAND>()
        val pricingIssueTokens = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            count = 3,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = pricingIssueTokens,
            ),
        )

        transactor.callPrimary { session ->
            for (pricingIssueToken in pricingIssueTokens) {
                val dbProductUniverseProductOptionPrice =
                    ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                assertThat(dbProductUniverseProductOptionPrice.status)
                    .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
            }
        }
    }

    @Test
    fun `transitions egregious pending rows to appealed when egregious enforcement is enabled`() {
        val brandToken = Token.generate<BRAND>()
        val egregiousPricingIssueToken = createPricingIssueToken(
            brandToken = brandToken,
            isEgregious = true,
        )
        val nonEgregiousPricingIssueToken = createPricingIssueToken(
            brandToken = brandToken,
            isEgregious = false,
        )

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(
                    egregiousPricingIssueToken,
                    nonEgregiousPricingIssueToken,
                ),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, egregiousPricingIssueToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.APPEALED)
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, nonEgregiousPricingIssueToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
        }
    }

    @Test
    fun `transitions egregious pending rows to rejected when egregious enforcement is disabled`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        val egregiousPricingIssueToken = createPricingIssueToken(
            brandToken = brandToken,
            isEgregious = true,
        )

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(egregiousPricingIssueToken),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, egregiousPricingIssueToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
        }
    }

    @Test
    fun `links every processed issue to the provided feedback row and sets product url for entries only`() {
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val egregiousPricingIssueToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        val nonEgregiousPricingIssueToken = createPricingIssueToken(brandToken = brandToken, isEgregious = false)
        val productUrl = "https://brand.example.com/product"

        val feedbackToken = transactor.callPrimary { session ->
            feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                reasons = listOf(CatalogMispricingResolutionReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                textReason = "we price differently on Faire",
            ).token
        }

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(
                    egregiousPricingIssueToken,
                    nonEgregiousPricingIssueToken,
                ),
                mispricingResolutionFeedbackToken = feedbackToken,
                feedbackProductUrlByToken = mapOf(egregiousPricingIssueToken to productUrl),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, egregiousPricingIssueToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.APPEALED)
            assertThat(
                ProductUniverseProductOptionPriceQueries.findByToken(session, nonEgregiousPricingIssueToken).status,
            ).isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)

            // The handler links to the existing feedback row without creating a new one.
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                    addEq(feedback.brandToken, brandToken)
                }.rowCount(),
            ).isEqualTo(1L)

            val feedbackIssues =
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                    addEq(feedbackIssue.cid.mispricingResolutionFeedbackToken, feedbackToken)
                }.list()
            assertThat(feedbackIssues.map { it.productUniverseProductOptionPriceToken })
                .containsExactlyInAnyOrder(egregiousPricingIssueToken, nonEgregiousPricingIssueToken)
            assertThat(
                feedbackIssues.single { it.productUniverseProductOptionPriceToken == egregiousPricingIssueToken }
                    .productUrl,
            ).isEqualTo(productUrl)
            assertThat(
                feedbackIssues.single { it.productUniverseProductOptionPriceToken == nonEgregiousPricingIssueToken }
                    .productUrl,
            ).isNull()
        }
    }

    @Test
    fun `sets is_selected_for_review on sampled tokens and leaves others null`() {
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val selectedToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        val unselectedToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)

        val feedbackToken = transactor.callPrimary { session ->
            feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                reasons = listOf(CatalogMispricingResolutionReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                textReason = null,
            ).token
        }

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(selectedToken, unselectedToken),
                mispricingResolutionFeedbackToken = feedbackToken,
                selectedForReviewTokens = setOf(selectedToken),
            ),
        )

        transactor.callPrimary { session ->
            val feedbackIssues =
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                    addEq(feedbackIssue.cid.mispricingResolutionFeedbackToken, feedbackToken)
                }.list()

            assertThat(
                feedbackIssues.single { it.productUniverseProductOptionPriceToken == selectedToken }
                    .isSelectedForReview,
            ).isTrue()
            assertThat(
                feedbackIssues.single { it.productUniverseProductOptionPriceToken == unselectedToken }
                    .isSelectedForReview,
            ).isFalse()
        }
    }

    @Test
    fun `does not create feedback issue rows when no feedback token is provided`() {
        val brandToken = Token.generate<BRAND>()
        val pricingIssueToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(pricingIssueToken),
            ),
        )

        transactor.callPrimary { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                    addEq(feedbackIssue.cid.productUniverseProductOptionPriceToken, pricingIssueToken)
                }.rowCount(),
            ).isEqualTo(0L)
        }
    }

    @Test
    fun `skips non-pending rows without raising`() {
        val brandToken = Token.generate<BRAND>()
        val pendingPricingIssueTokens = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            count = 2,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val nonPendingTokensByStatus = listOf(
            ProductUniverseProductOptionPriceStatus.RESOLVED,
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            ProductUniverseProductOptionPriceStatus.REJECTED,
            ProductUniverseProductOptionPriceStatus.APPEALED,
        ).associateWith { status ->
            pricingIssueTestHelper.createPricingIssueTokens(
                brandToken = brandToken,
                count = 1,
                capturedAt = clock.currentDateTime(),
                status = status,
            ).single()
        }

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = pendingPricingIssueTokens + nonPendingTokensByStatus.values,
            ),
        )

        transactor.callPrimary { session ->
            for (pendingToken in pendingPricingIssueTokens) {
                assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, pendingToken).status)
                    .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
            }
            for ((status, token) in nonPendingTokensByStatus) {
                assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, token).status)
                    .isEqualTo(status)
            }
        }
    }

    @Test
    fun `does not touch rows belonging to a different brand`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val brandAPricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandA,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandB,
                productUniverseProductOptionPriceTokens = listOf(brandAPricingIssueToken),
            ),
        )

        transactor.callPrimary { session ->
            val dbProductUniverseProductOptionPrice =
                ProductUniverseProductOptionPriceQueries.findByToken(session, brandAPricingIssueToken)
            assertThat(dbProductUniverseProductOptionPrice.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `publishes HIDE when last egregious pending issue is rejected`() {
        val brandToken = Token.generate<BRAND>()
        val egregiousToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        eventBus.clearAllEvents()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(egregiousToken),
            ),
        )

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.type).isEqualTo(MSRP_EGREGIOUS_PRICING_ENFORCEMENT)
        assertThat(event.brandToken).isEqualTo(brandToken)
        assertThat(event.operation).isEqualTo(HIDE)
    }

    @Test
    fun `publishes HIDE when only remaining egregious pending issues are outside the lookback window`() {
        val brandToken = Token.generate<BRAND>()
        val recentEgregiousToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        createPricingIssueToken(
            brandToken = brandToken,
            isEgregious = true,
            capturedAt = clock.currentDateTime().minusDays(31),
        )
        eventBus.clearAllEvents()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(recentEgregiousToken),
            ),
        )

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(HIDE)
    }

    @Test
    fun `does not publish HIDE when egregious pending issues remain`() {
        val brandToken = Token.generate<BRAND>()
        val firstEgregiousToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        eventBus.clearAllEvents()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(firstEgregiousToken),
            ),
        )

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `does not publish HIDE when only non-egregious issues are rejected`() {
        val brandToken = Token.generate<BRAND>()
        val nonEgregiousToken = createPricingIssueToken(brandToken = brandToken, isEgregious = false)
        eventBus.clearAllEvents()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(nonEgregiousToken),
            ),
        )

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `does not publish HIDE when egregious enforcement is disabled for the brand`() {
        val brandToken = Token.generate<BRAND>()
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val egregiousToken = createPricingIssueToken(brandToken = brandToken, isEgregious = true)
        eventBus.clearAllEvents()

        jobHandler.handle(
            RejectProductUniverseProductOptionPricesJob(
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = listOf(egregiousToken),
            ),
        )

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    private fun createPricingIssueToken(
        brandToken: Token<BRAND>,
        isEgregious: Boolean,
        capturedAt: DateTime = clock.currentDateTime(),
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return transactor.callPrimary { session ->
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = isEgregious,
            ).token
        }
    }
}
