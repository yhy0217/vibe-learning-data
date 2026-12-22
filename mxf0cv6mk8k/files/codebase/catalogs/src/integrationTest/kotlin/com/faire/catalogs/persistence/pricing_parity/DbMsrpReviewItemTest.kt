package com.faire.catalogs.persistence.pricing_parity
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val SELLER_NAME = "Acme Resellers LLC"
private const val QA_SELLER_NAME = "Warehouse Direct"

private val BRAND_MATCH_OUTCOME_NAMES = listOf(
    "BRAND_MATCH_OUTCOME_UNKNOWN",
    "BRAND_MATCH_OUTCOME_CONFIRMED",
    "BRAND_MATCH_OUTCOME_SELLER_NOT_FOUND",
    "BRAND_MATCH_OUTCOME_THIRD_PARTY",
    "BRAND_MATCH_OUTCOME_PRODUCT_SOLD_OUT",
    "BRAND_MATCH_OUTCOME_BROKEN_SOURCE_URL",
    "BRAND_MATCH_OUTCOME_OTHER",
    "BRAND_MATCH_OUTCOME_UNRECOGNIZED",
)

private val BRAND_MATCH_REASON_OUTCOMES = listOf(
    MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_SELLER_NOT_FOUND
        to MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_SELLER_NOT_FOUND,
    MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY
        to MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY,
    MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_PRODUCT_SOLD_OUT
        to MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_PRODUCT_SOLD_OUT,
    MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_BROKEN_SOURCE_URL
        to MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_BROKEN_SOURCE_URL,
    MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_OTHER
        to MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_OTHER,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbMsrpReviewItemTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var itemFactory: DbMsrpReviewItem.Factory

    @Inject
    private lateinit var auditFactory: DbMsrpReviewAudit.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private fun newBrand(): BrandEvent = brandBuilderProvider.get().build()

    @Test
    fun `item with every reviewer and finding column populated round-trips through Yawn`() {
        val expectedAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val expectedInitialReviewerToken = Token.generate<USER>()
        val expectedQaReviewerToken = Token.generate<USER>()
        val expectedDeEscalatedByUserToken = Token.generate<USER>()
        val expectedUpdatedByOpsUserToken = Token.generate<USER>()
        val expectedInitialReviewAssignedAt = DateTime.parse("2026-05-14T10:00:00Z")
        val expectedInitialReviewCompletedAt = DateTime.parse("2026-05-14T10:05:00Z")
        val expectedQaReviewAssignedAt = DateTime.parse("2026-05-14T11:00:00Z")
        val expectedQaReviewCompletedAt = DateTime.parse("2026-05-14T11:05:00Z")
        val expectedEscalatedAt = DateTime.parse("2026-05-14T12:00:00Z")
        val expectedDeEscalatedAt = DateTime.parse("2026-05-14T13:00:00Z")
        val expectedObservedPriceCurrency = CurrencyUnit.USD

        val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = expectedAuditToken)
            dbItem.qaReviewRequired = true
            dbItem.initialReviewerToken = expectedInitialReviewerToken
            dbItem.initialReviewAssignedAt = expectedInitialReviewAssignedAt
            dbItem.initialReviewCompletedAt = expectedInitialReviewCompletedAt
            dbItem.initialReviewComment = "initial reviewer comment"
            dbItem.noMatchReason = MsrpReviewNoMatchReason.SKU
            dbItem.noPriceReason = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE
            dbItem.brandMatchConfirmed = false
            dbItem.brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY
            dbItem.sellerName = SELLER_NAME
            dbItem.observedPriceMinor = 1_999L
            dbItem.observedPriceCurrency = expectedObservedPriceCurrency
            dbItem.observedCaseSize = 12L
            dbItem.qaReviewerToken = expectedQaReviewerToken
            dbItem.qaReviewAssignedAt = expectedQaReviewAssignedAt
            dbItem.qaReviewCompletedAt = expectedQaReviewCompletedAt
            dbItem.qaReviewComment = "qa diverged from initial"
            dbItem.hasQaChangedMatch = true
            dbItem.hasQaChangedPriceFound = true
            dbItem.hasQaChangedPrice = true
            dbItem.hasQaChangedCaseSize = true
            dbItem.escalatedAt = expectedEscalatedAt
            dbItem.deEscalatedAt = expectedDeEscalatedAt
            dbItem.deEscalatedByUserToken = expectedDeEscalatedByUserToken
            dbItem.opsComment = "senior agent resolved"
            dbItem.updatedByOpsUserToken = expectedUpdatedByOpsUserToken
            dbItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                addEq(item.token, savedItemToken)
            }.uniqueResult()!!

            with(dbItem) {
                assertThat(token).isEqualTo(savedItemToken)
                assertThat(auditToken).isEqualTo(expectedAuditToken)
                assertThat(qaReviewRequired).isTrue()
                assertThat(initialReviewerToken).isEqualTo(expectedInitialReviewerToken)
                assertThat(initialReviewAssignedAt).isEqualTo(expectedInitialReviewAssignedAt)
                assertThat(initialReviewCompletedAt).isEqualTo(expectedInitialReviewCompletedAt)
                assertThat(initialReviewComment).isEqualTo("initial reviewer comment")
                assertThat(noMatchReason).isEqualTo(MsrpReviewNoMatchReason.SKU)
                assertThat(noPriceReason).isEqualTo(MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE)
                assertThat(brandMatchConfirmed).isFalse()
                assertThat(brandMatchReason)
                    .isEqualTo(MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY)
                assertThat(sellerName).isEqualTo(SELLER_NAME)
                assertThat(observedPriceMinor).isEqualTo(1_999L)
                assertThat(observedPriceCurrency).isEqualTo(expectedObservedPriceCurrency)
                assertThat(observedCaseSize).isEqualTo(12L)
                assertThat(qaReviewerToken).isEqualTo(expectedQaReviewerToken)
                assertThat(qaReviewAssignedAt).isEqualTo(expectedQaReviewAssignedAt)
                assertThat(qaReviewCompletedAt).isEqualTo(expectedQaReviewCompletedAt)
                assertThat(qaReviewComment).isEqualTo("qa diverged from initial")
                assertThat(hasQaChangedMatch).isTrue()
                assertThat(hasQaChangedPriceFound).isTrue()
                assertThat(hasQaChangedPrice).isTrue()
                assertThat(hasQaChangedCaseSize).isTrue()
                assertThat(escalatedAt).isEqualTo(expectedEscalatedAt)
                assertThat(deEscalatedAt).isEqualTo(expectedDeEscalatedAt)
                assertThat(deEscalatedByUserToken).isEqualTo(expectedDeEscalatedByUserToken)
                assertThat(opsComment).isEqualTo("senior agent resolved")
                assertThat(updatedByOpsUserToken).isEqualTo(expectedUpdatedByOpsUserToken)
            }
        }
    }

    @Test
    fun `no match reason enum round-trips through every value`() {
        for (value in MsrpReviewNoMatchReason.entries) {
            val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
            val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.noMatchReason = value
                dbItem.token
            }

            transactor.callPrimaryReadOnly { session ->
                val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                    addEq(item.token, savedItemToken)
                }.uniqueResult()!!
                assertThat(dbItem.noMatchReason).isEqualTo(value)
            }
        }
    }

    @Test
    fun `no price reason enum round-trips through every value`() {
        for (value in MsrpReviewNoPriceReason.entries) {
            val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
            val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.noPriceReason = value
                dbItem.token
            }

            transactor.callPrimaryReadOnly { session ->
                val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                    addEq(item.token, savedItemToken)
                }.uniqueResult()!!
                assertThat(dbItem.noPriceReason).isEqualTo(value)
            }
        }
    }

    @Test
    fun `initial review bypass status enum round-trips through every value`() {
        for (value in MsrpReviewInitialReviewBypassStatus.entries) {
            val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
            val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.initialReviewBypassStatus = value
                dbItem.token
            }

            transactor.callPrimaryReadOnly { session ->
                val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                    addEq(item.token, savedItemToken)
                }.uniqueResult()!!
                assertThat(dbItem.initialReviewBypassStatus).isEqualTo(value)
            }
        }
    }

    @Test
    fun `resetInitialReviewAsOpsUser clears initial review bypass status`() {
        val opsUserToken = Token.generate<USER>()
        val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED
            dbItem.initialReviewCompletedAt = DateTime.parse("2026-05-14T10:05:00Z")
            dbItem.brandMatchConfirmed = false
            dbItem.brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY
            dbItem.sellerName = SELLER_NAME
            dbItem.qaHoldReason = MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED
            dbItem.resetInitialReviewAsOpsUser(opsUserToken)
            dbItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                addEq(item.token, savedItemToken)
            }.uniqueResult()!!

            assertThat(dbItem.initialReviewBypassStatus).isNull()
            assertThat(dbItem.initialReviewCompletedAt).isNull()
            assertThat(dbItem.brandMatchConfirmed).isNull()
            assertThat(dbItem.brandMatchReason).isNull()
            assertThat(dbItem.sellerName).isNull()
            assertThat(dbItem.qaHoldReason).isNull()
            assertThat(dbItem.updatedByOpsUserToken).isEqualTo(opsUserToken)
        }
    }

    @Test
    fun `resetInitialReviewAsOpsUser clears qaReviewRequired along with qaHoldReason`() {
        val opsUserToken = Token.generate<USER>()
        val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.qaReviewRequired = true
            dbItem.qaHoldReason = MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED
            dbItem.resetInitialReviewAsOpsUser(opsUserToken)
            dbItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbItem = loadItem(session, savedItemToken)
            assertThat(dbItem.qaReviewRequired).isFalse()
            assertThat(dbItem.qaHoldReason).isNull()
        }
    }

    @Test
    fun `qa hold reason enum round-trips through every value`() {
        for (value in MsrpReviewQaHoldReason.entries) {
            val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
            val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.qaHoldReason = value
                dbItem.token
            }

            transactor.callPrimaryReadOnly { session ->
                val dbItem = session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
                    addEq(item.token, savedItemToken)
                }.uniqueResult()!!
                assertThat(dbItem.qaHoldReason).isEqualTo(value)
            }
        }
    }

    @Test
    fun `sellerName persists through completeInitialReview completeQaReview and editReviewAsOpsUser`() {
        val initialReviewerToken = Token.generate<USER>()
        val qaReviewerToken = Token.generate<USER>()
        val opsUserToken = Token.generate<USER>()
        val completedAt = DateTime.parse("2026-05-14T10:05:00Z")
        val initialSellerName = SELLER_NAME
        val qaSellerName = QA_SELLER_NAME
        val opsSellerName = "Ops Wholesale"

        val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.completeInitialReview(
                completedAt = completedAt,
                reviewerToken = initialReviewerToken,
                noMatchReason = MsrpReviewNoMatchReason.SKU,
                noPriceReason = null,
                observedPriceMinor = null,
                observedPriceCurrency = null,
                observedCaseSize = null,
                comment = "initial",
                brandMatchOutcome = null,
                sellerName = initialSellerName,
            )
            dbItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(loadItem(session, savedItemToken).sellerName).isEqualTo(initialSellerName)
        }

        transactor.callPrimary { session ->
            loadItem(session, savedItemToken).completeQaReview(
                completedAt = completedAt.plusMinutes(5),
                reviewerToken = qaReviewerToken,
                noMatchReason = MsrpReviewNoMatchReason.COLOR,
                noPriceReason = null,
                observedPriceMinor = null,
                observedPriceCurrency = null,
                observedCaseSize = null,
                comment = "qa",
                brandMatchOutcome = null,
                sellerName = qaSellerName,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(loadItem(session, savedItemToken).sellerName).isEqualTo(qaSellerName)
        }

        transactor.callPrimary { session ->
            loadItem(session, savedItemToken).editReviewAsOpsUser(
                updatedByOpsUserToken = opsUserToken,
                noMatchReason = MsrpReviewNoMatchReason.SKU,
                noPriceReason = null,
                observedPriceMinor = null,
                observedPriceCurrency = null,
                observedCaseSize = null,
                comment = "ops",
                brandMatchOutcome = null,
                sellerName = opsSellerName,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(loadItem(session, savedItemToken).sellerName).isEqualTo(opsSellerName)
        }
    }

    @Test
    fun `resetQaReviewAsOpsUser leaves sellerName, qaHoldReason, and qaReviewRequired unchanged`() {
        val opsUserToken = Token.generate<USER>()
        val savedItemToken: Token<MSRP_REVIEW_ITEM> = transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.sellerName = SELLER_NAME
            dbItem.qaHoldReason = MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED
            dbItem.qaReviewRequired = true
            dbItem.resetQaReviewAsOpsUser(opsUserToken)
            dbItem.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbItem = loadItem(session, savedItemToken)
            assertThat(dbItem.sellerName).isEqualTo(SELLER_NAME)
            assertThat(dbItem.qaHoldReason).isEqualTo(MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED)
            assertThat(dbItem.qaReviewRequired).isTrue()
        }
    }

    @Test
    fun `entity confirmed Brand Match stores true with a null reason and reads back as CONFIRMED`() {
        val savedItemToken = persistBrandMatchOutcome(
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = loadItem(session, savedItemToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isTrue()
                assertThat(brandMatchReason).isNull()
                assertThat(BRAND_MATCH_OUTCOME_NAMES).doesNotContain(brandMatchReason?.name)
                assertThat(toWire(wireAdapter).brandMatchOutcome)
                    .isEqualTo(MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED)
            }
        }
    }

    @Test
    fun `each Brand Match reason stores the deployed reason name and reads back as the matching outcome`() {
        for ((outcome, reason) in BRAND_MATCH_REASON_OUTCOMES) {
            val savedItemToken = persistBrandMatchOutcome(outcome)

            transactor.callPrimaryReadOnly { session ->
                val dbItem = loadItem(session, savedItemToken)
                with(dbItem) {
                    assertThat(brandMatchConfirmed).isFalse()
                    assertThat(brandMatchReason).isEqualTo(reason)
                    assertThat(brandMatchReason!!.name).isEqualTo(reason.name)
                    assertThat(BRAND_MATCH_OUTCOME_NAMES).doesNotContain(brandMatchReason!!.name)
                    assertThat(toWire(wireAdapter).brandMatchOutcome).isEqualTo(outcome)
                }
            }
        }
    }

    @Test
    fun `unknown Brand Match outcome stores null columns and reads back as unset`() {
        val savedItemToken = persistBrandMatchOutcome(
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = loadItem(session, savedItemToken)
            with(dbItem) {
                assertThat(brandMatchConfirmed).isNull()
                assertThat(brandMatchReason).isNull()
                assertThat(BRAND_MATCH_OUTCOME_NAMES).doesNotContain(brandMatchReason?.name)
                assertThat(toWire(wireAdapter).brandMatchOutcome).isNull()
            }
        }
    }

    @Test
    fun `false confirmed with a null reason reads back as unset`() {
        transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.brandMatchConfirmed = false
            dbItem.brandMatchReason = null
            assertThat(dbItem.toWire(wireAdapter).brandMatchOutcome).isNull()
        }
    }

    @Test
    fun `audit and item lazy-load each other via the bidirectional reference`() {
        val brand = newBrand()
        val (savedAuditToken, savedItemTokens) = transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)
            val itemTokens = (1..3).mapToSet {
                itemFactory.create(session = session, auditToken = dbAudit.token).token
            }
            dbAudit.token to itemTokens
        }

        transactor.callPrimaryReadOnly { session ->
            val dbAudit = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, savedAuditToken)
            }.uniqueResult()!!

            assertThat(dbAudit.reviewItems.mapToSet { it.token }).isEqualTo(savedItemTokens)
            assertThat(dbAudit.reviewItems).allSatisfy { dbItem ->
                assertThat(dbItem.auditToken).isEqualTo(savedAuditToken)
                assertThat(dbItem.audit.token).isEqualTo(savedAuditToken)
                assertThat(dbItem.audit.brandToken).isEqualTo(brand.token)
                assertThat(dbItem.audit.state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            }
        }
    }

    private fun persistBrandMatchOutcome(
        outcome: MsrpReviewItem.BrandMatchOutcome?,
    ): Token<MSRP_REVIEW_ITEM> {
        return transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = Token.generate())
            dbItem.completeInitialReview(
                completedAt = DateTime.parse("2026-05-14T10:05:00Z"),
                reviewerToken = Token.generate(),
                noMatchReason = null,
                noPriceReason = null,
                observedPriceMinor = null,
                observedPriceCurrency = null,
                observedCaseSize = null,
                comment = null,
                brandMatchOutcome = outcome,
            )
            dbItem.token
        }
    }

    private fun loadItem(
        session: ReadSession,
        token: Token<MSRP_REVIEW_ITEM>,
    ): DbMsrpReviewItem {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { item ->
            addEq(item.token, token)
        }.uniqueResult()!!
    }
}
