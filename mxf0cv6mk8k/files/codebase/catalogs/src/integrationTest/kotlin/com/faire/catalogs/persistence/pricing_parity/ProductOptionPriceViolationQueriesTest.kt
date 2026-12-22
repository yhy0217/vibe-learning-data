package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductOptionPriceViolationQueriesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Test
    fun `aggregate counts exclude appealed violations`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val unresolvedProductToken = Token.generate<PRODUCT>()
        val resolvedProductToken = Token.generate<PRODUCT>()
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-291") {
            transactor.callPrimary { session ->
                saveViolation(session, auditToken, unresolvedProductToken, ViolationState.NEEDS_REVIEW)
                saveViolation(session, auditToken, unresolvedProductToken, ViolationState.NEEDS_REVIEW)
                saveViolation(session, auditToken, resolvedProductToken, ViolationState.RESOLVED)
                saveViolation(session, auditToken, resolvedProductToken, ViolationState.RESOLVED)
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolutionType = ResolutionType.APPEALED,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductOptionPriceViolationQueries.countDistinctValidProductsByPricingViolationAuditToken(
                    session,
                    auditToken,
                ),
            ).isEqualTo(2)
            assertThat(
                ProductOptionPriceViolationQueries.countResolvedValidByPricingViolationAuditToken(
                    session,
                    auditToken,
                ),
            ).isEqualTo(2)
            assertThat(
                ProductOptionPriceViolationQueries.countDistinctUnresolvedValidProductsByPricingViolationAuditToken(
                    session,
                    auditToken,
                ),
            ).isEqualTo(1)
        }
    }

    @Test
    fun `latest valid resolved at ignores appealed and unresolved violations`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val latestValidFix = DateTime.parse("2026-11-20T10:00:00Z")
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-862") {
            transactor.callPrimary { session ->
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolvedAt = latestValidFix.minusDays(2),
                )
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolvedAt = latestValidFix,
                )
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolutionType = ResolutionType.APPEALED,
                    resolvedAt = latestValidFix.plusDays(1),
                )
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.NEEDS_REVIEW,
                    resolvedAt = latestValidFix.plusDays(2),
                )
            }
        }

        val latest = transactor.callPrimaryReadOnly { session ->
            ProductOptionPriceViolationQueries.findLatestValidResolvedAtByPricingViolationAuditToken(session, auditToken)
        }

        assertThat(latest?.millis).isEqualTo(latestValidFix.millis)
    }

    @Test
    fun `latest valid resolved at is null when a valid resolved violation has no resolved at`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-862") {
            transactor.callPrimary { session ->
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolvedAt = DateTime.parse("2026-11-20T10:00:00Z"),
                )
                saveViolation(session, auditToken, Token.generate(), ViolationState.RESOLVED)
            }
        }

        val latest = transactor.callPrimaryReadOnly { session ->
            ProductOptionPriceViolationQueries.findLatestValidResolvedAtByPricingViolationAuditToken(session, auditToken)
        }

        assertThat(latest).isNull()
    }

    @Test
    fun `latest valid resolved at ignores an appealed violation with no resolved at`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val validFix = DateTime.parse("2026-11-20T10:00:00Z")
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-862") {
            transactor.callPrimary { session ->
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolvedAt = validFix,
                )
                saveViolation(
                    session = session,
                    auditToken = auditToken,
                    productToken = Token.generate(),
                    violationState = ViolationState.RESOLVED,
                    resolutionType = ResolutionType.APPEALED,
                )
            }
        }

        val latest = transactor.callPrimaryReadOnly { session ->
            ProductOptionPriceViolationQueries.findLatestValidResolvedAtByPricingViolationAuditToken(session, auditToken)
        }

        assertThat(latest?.millis).isEqualTo(validFix.millis)
    }

    @Test
    fun `latest valid resolved at is null without resolved violations`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-862") {
            transactor.callPrimary { session ->
                saveViolation(session, auditToken, Token.generate(), ViolationState.NEEDS_REVIEW)
            }
        }

        val latest = transactor.callPrimaryReadOnly { session ->
            ProductOptionPriceViolationQueries.findLatestValidResolvedAtByPricingViolationAuditToken(session, auditToken)
        }

        assertThat(latest).isNull()
    }

    private fun saveViolation(
        session: WriteSession,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        productToken: Token<PRODUCT>,
        violationState: ViolationState,
        resolutionType: ResolutionType? = null,
        resolvedAt: DateTime? = null,
    ) {
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = resolvedAt,
            firstDelistedAt = null,
            resolutionType = resolutionType,
            violationState = violationState,
            targetPrice = FaireMoney(amountCents = 20L, currency = "USD"),
            sourceProductLink = null,
            pricingViolationAuditToken = auditToken,
            pricingReviewProductToken = null,
            priceLastUpdated = null,
            createdAt = null,
            updatedAt = null,
        )
        val dbViolation = DbCatalogProductOptionPriceViolation()
        dbViolation.initialize(session, event)
        dbViolation.sync(event)
        session.save(dbViolation)
    }
}
