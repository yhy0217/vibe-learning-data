package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision.APPROVED
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision.REJECTED
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementBrandEmailData
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailPayloadService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementIssueDeadlines
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult.ENQUEUED
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult.RECIPIENT_NOT_FOUND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED as ISSUE_REJECTED

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDecisionEmailSenderTest {

    private val transactor = mockk<Transactor>()
    private val deadlineResolver = mockk<MsrpEnforcementDeadlineResolver>()
    private val emailPayloadService = mockk<MsrpEnforcementEmailPayloadService>()
    private val appealAcceptedBrazeEventSender = mockk<MsrpEnforcementAppealAcceptedBrazeEventSender>()
    private val appealRejectedBrazeEventSender = mockk<MsrpEnforcementAppealRejectedBrazeEventSender>()
    private val clock = mockk<Clock>()

    private val sender = MsrpAppealDecisionEmailSender(
        transactor = transactor,
        deadlineResolver = deadlineResolver,
        emailPayloadService = emailPayloadService,
        appealAcceptedBrazeEventSender = appealAcceptedBrazeEventSender,
        appealRejectedBrazeEventSender = appealRejectedBrazeEventSender,
        clock = clock,
    )

    private val brandToken = Token.generate<BRAND>()
    private val decidedAfter = DateTime(2026, 6, 10, 0, 0, 0, DateTimeZone.UTC)
    private val emailedAt = DateTime(2026, 6, 15, 12, 0, 0, DateTimeZone.UTC)
    private val resolutionDeadlineDays = 14

    // deadline = readyForActionsAt + 14 days = 2026-05-15
    private val readyForActionsAt = DateTime(2026, 5, 1, 0, 0, 0, DateTimeZone.UTC)
    private val submittedAfterDeadline = DateTime(2026, 5, 20, 0, 0, 0, DateTimeZone.UTC)

    private val acceptedParams = mutableListOf<MsrpEnforcementAppealAcceptedEventParameters>()
    private val rejectedParams = mutableListOf<MsrpEnforcementAppealRejectedEventParameters>()
    private var replicaReadCallCount = 0
    private var primaryWriteCallCount = 0
    private var loadEmailDataCallCount = 0

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpViolationAppealQueries)
        mockkObject(MispricingResolutionFeedbackQueries)
        mockkObject(MispricingResolutionFeedbackIssueQueries)
        mockkObject(ProductUniverseProductOptionPriceQueries)
        acceptedParams.clear()
        rejectedParams.clear()
        replicaReadCallCount = 0
        primaryWriteCallCount = 0
        loadEmailDataCallCount = 0
        every { clock.currentDateTime() } returns emailedAt
        every { deadlineResolver.issueDeadlinesFor(any(), brandToken) } returns MsrpEnforcementIssueDeadlines(
            openEnforcementCycle = null,
            resolutionDeadlineDays = resolutionDeadlineDays,
        )
        every { appealAcceptedBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            acceptedParams += secondArg<MsrpEnforcementAppealAcceptedEventParameters>()
            ENQUEUED
        }
        every { appealRejectedBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            rejectedParams += secondArg<MsrpEnforcementAppealRejectedEventParameters>()
            ENQUEUED
        }
        every { transactor.callReplicaReadOnly(any<(ReadSession) -> Any>()) } answers {
            replicaReadCallCount++
            firstArg<(ReadSession) -> Any>().invoke(mockk(relaxed = true))
        }
        every<Any> { transactor.callPrimary(any(), any()) } answers {
            primaryWriteCallCount++
            secondArg<KSessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        every { emailPayloadService.loadEmailData(brandToken) } answers {
            loadEmailDataCallCount++
            emailData()
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpViolationAppealQueries)
        unmockkObject(MispricingResolutionFeedbackQueries)
        unmockkObject(MispricingResolutionFeedbackIssueQueries)
        unmockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @Test
    fun `any pending issue sends only rejected email and stamps appeals`() {
        val session = mockk<ReadSession>()
        val approvedFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val rejectedFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val appeals = listOf(
            fakeAppeal(session, APPROVED, approvedFeedbackToken),
            fakeAppeal(session, REJECTED, rejectedFeedbackToken),
        )
        stubPrimaryReads(
            session = session,
            appeals = appeals,
            issueStatusesByFeedbackToken = mapOf(
                approvedFeedbackToken to listOf(ISSUE_REJECTED),
                rejectedFeedbackToken to listOf(PENDING),
            ),
            feedbackReasonsByToken = mapOf(approvedFeedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE)),
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams).isEmpty()
        assertThat(rejectedParams).hasSize(1)
        assertThat(rejectedParams.single().brandToken).isEqualTo(brandToken)
        assertThat(rejectedParams.single().source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
        assertThat(replicaReadCallCount).isEqualTo(1)
        assertThat(primaryWriteCallCount).isEqualTo(1)
    }

    @Test
    fun `some rejected issues with no pending send one accepted email`() {
        val session = mockk<ReadSession>()
        val firstFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val secondFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val appeals = listOf(
            fakeAppeal(session, APPROVED, firstFeedbackToken),
            fakeAppeal(session, APPROVED, secondFeedbackToken),
        )
        stubPrimaryReads(
            session = session,
            appeals = appeals,
            issueStatusesByFeedbackToken = mapOf(
                firstFeedbackToken to listOf(ISSUE_REJECTED),
                secondFeedbackToken to listOf(ISSUE_REJECTED, RESOLVED),
            ),
            feedbackReasonsByToken = mapOf(
                firstFeedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                secondFeedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE),
            ),
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams).containsExactly(
            MsrpEnforcementAppealAcceptedEventParameters(
                brandToken = brandToken,
                wasFlaggedByMistake = false,
                restorationExpected = false,
            ),
        )
        assertThat(rejectedParams).isEmpty()
    }

    @Test
    fun `accepted email is restoration-expected when an approved appeal was downranked during review`() {
        val session = mockk<ReadSession>()
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        stubPrimaryReads(
            session = session,
            appeals = listOf(fakeAppeal(session, APPROVED, feedbackToken, submittedAt = submittedAfterDeadline)),
            issueStatusesByFeedbackToken = mapOf(feedbackToken to listOf(ISSUE_REJECTED)),
            feedbackReasonsByToken = mapOf(feedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE)),
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams).containsExactly(
            MsrpEnforcementAppealAcceptedEventParameters(
                brandToken = brandToken,
                wasFlaggedByMistake = false,
                restorationExpected = true,
            ),
        )
        assertThat(rejectedParams).isEmpty()
    }

    @Test
    fun `all resolved or invalid issues send no email but still stamp appeals`() {
        val session = mockk<ReadSession>()
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        stubPrimaryReads(
            session = session,
            appeals = listOf(fakeAppeal(session, APPROVED, feedbackToken)),
            issueStatusesByFeedbackToken = mapOf(feedbackToken to listOf(RESOLVED, INVALID)),
            feedbackReasonsByToken = mapOf(),
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams).isEmpty()
        assertThat(rejectedParams).isEmpty()
        assertThat(replicaReadCallCount).isEqualTo(1)
        assertThat(primaryWriteCallCount).isEqualTo(1)
        assertThat(loadEmailDataCallCount).isEqualTo(0)
    }

    @Test
    fun `wasFlaggedByMistake is true when any accepted appeal has a mistake reason`() {
        val session = mockk<ReadSession>()
        val mistakeFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val otherFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        val appeals = listOf(
            fakeAppeal(session, APPROVED, otherFeedbackToken),
            fakeAppeal(session, APPROVED, mistakeFeedbackToken),
        )
        stubPrimaryReads(
            session = session,
            appeals = appeals,
            issueStatusesByFeedbackToken = mapOf(
                otherFeedbackToken to listOf(ISSUE_REJECTED),
                mistakeFeedbackToken to listOf(ISSUE_REJECTED),
            ),
            feedbackReasonsByToken = mapOf(
                otherFeedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                mistakeFeedbackToken to listOf(DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            ),
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams.single().wasFlaggedByMistake).isTrue()
        assertThat(rejectedParams).isEmpty()
    }

    @Test
    fun `skips rejected email when brand has no pending issues but still stamps appeals`() {
        val session = mockk<ReadSession>()
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        stubPrimaryReads(
            session = session,
            appeals = listOf(fakeAppeal(session, REJECTED, feedbackToken)),
            issueStatusesByFeedbackToken = mapOf(feedbackToken to listOf(PENDING)),
            feedbackReasonsByToken = mapOf(),
        )
        every { emailPayloadService.loadEmailData(brandToken) } answers {
            loadEmailDataCallCount++
            null
        }

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(rejectedParams).isEmpty()
        assertThat(acceptedParams).isEmpty()
        assertThat(replicaReadCallCount).isEqualTo(1)
        assertThat(primaryWriteCallCount).isEqualTo(1)
    }

    @Test
    fun `no appeals does nothing`() {
        val session = mockk<ReadSession>()
        stubPrimaryReads(
            session = session,
            appeals = listOf(),
            issueStatusesByFeedbackToken = mapOf(),
            feedbackReasonsByToken = mapOf(),
        )

        sender.sendForBrand(brandToken, decidedAfter)

        assertThat(acceptedParams).isEmpty()
        assertThat(rejectedParams).isEmpty()
        assertThat(replicaReadCallCount).isEqualTo(1)
        assertThat(primaryWriteCallCount).isEqualTo(0)
        assertThat(loadEmailDataCallCount).isEqualTo(0)
    }

    @Test
    fun `recipient cannot be resolved - reports the failure and leaves appeals unstamped`() {
        val session = mockk<ReadSession>()
        val feedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        stubPrimaryReads(
            session = session,
            appeals = listOf(fakeAppeal(session, APPROVED, feedbackToken)),
            issueStatusesByFeedbackToken = mapOf(feedbackToken to listOf(ISSUE_REJECTED)),
            feedbackReasonsByToken = mapOf(feedbackToken to listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE)),
        )
        every { appealAcceptedBrazeEventSender.compileAndSendForBrand(any(), any()) } returns RECIPIENT_NOT_FOUND

        val failure = sender.sendForBrand(brandToken, decidedAfter)

        assertThat(failure).isEqualTo(RECIPIENT_NOT_FOUND)
        assertThat(primaryWriteCallCount).isEqualTo(0)
    }

    private fun stubPrimaryReads(
        session: ReadSession,
        appeals: List<DbCatalogMsrpViolationAppeal>,
        issueStatusesByFeedbackToken: Map<
            Token<MISPRICING_RESOLUTION_FEEDBACK>,
            List<ProductUniverseProductOptionPriceStatus>,
            >,
        feedbackReasonsByToken: Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, List<CatalogMispricingResolutionReason>>,
        isEgregious: Boolean = false,
        readyForActionsAt: DateTime? = null,
    ) {
        session.hashCode()
        every {
            MsrpViolationAppealQueries.findDecidedWithoutEmailSentByBrand(
                session = any(),
                brandToken = brandToken,
                decidedAfter = decidedAfter,
            )
        } returns appeals

        val priceTokensByFeedbackToken = issueStatusesByFeedbackToken.mapValues { (_, statuses) ->
            statuses.map { Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() }
        }
        every {
            MispricingResolutionFeedbackIssueQueries.findPriceTokensByFeedbackTokens(
                session = any(),
                feedbackTokens = any(),
            )
        } answers {
            val requested = secondArg<Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>>()
            priceTokensByFeedbackToken.filterKeys { it in requested }
        }

        val prices = priceTokensByFeedbackToken.flatMap { (feedbackToken, priceTokens) ->
            val statuses = issueStatusesByFeedbackToken.getValue(feedbackToken)
            priceTokens.zip(statuses) { priceToken, status ->
                mockk<DbCatalogProductUniverseProductOptionPrice>(relaxed = true) {
                    every { token } returns priceToken
                    every { this@mockk.status } returns status
                    every { this@mockk.isEgregious } returns isEgregious
                    every { this@mockk.readyForActionsAt } returns readyForActionsAt
                }
            }
        }
        every {
            ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
                session = any(),
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = any(),
            )
        } answers {
            val requested = thirdArg<List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>>().toSet()
            prices.filter { it.token in requested }
        }

        every {
            MispricingResolutionFeedbackQueries.findReasonsByTokens(
                session = any(),
                tokens = any(),
            )
        } returns feedbackReasonsByToken
    }

    private fun fakeAppeal(
        session: ReadSession,
        decision: CatalogMsrpAppealDecision,
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        submittedAt: DateTime = decidedAfter,
    ): DbCatalogMsrpViolationAppeal {
        session.hashCode()
        return mockk(relaxed = true) {
            every { token } returns Token.generate<MSRP_REVIEW_AUDIT_APPEAL>()
            every { mispricingResolutionFeedbackToken } returns feedbackToken
            every { this@mockk.decision } returns decision
            every { createdAt } returns submittedAt
        }
    }

    private fun emailData(): MsrpEnforcementBrandEmailData {
        return MsrpEnforcementBrandEmailData(
            brandToken = brandToken,
            egregiousPendingIssuesCount = 2L,
            nonEgregiousPendingIssuesCount = 1L,
            resolutionDueAt = 123L,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
    }
}
