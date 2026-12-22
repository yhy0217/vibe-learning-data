package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewEscalationManager
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val ESCALATED_AT = DateTime.parse("2026-06-01T10:00:00Z")
private val DE_ESCALATED_AT = DateTime.parse("2026-06-01T11:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewEscalationManagerTest {
    private val session = mockk<WriteSession>(relaxed = true)
    private val manager = MsrpReviewEscalationManager()

    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
    private val dbAudit = mockk<DbMsrpReviewAudit>()

    private val deEscalatedByToken = Token.generate<USER>()
    private val updatedByOpsToken = Token.generate<USER>()

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewItemQueries)
        every { dbAudit.token } returns auditToken
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewItemQueries)
    }

    @Test
    fun `escalate — does nothing when the list is empty`() {
        assertThatCode {
            manager.escalateReviewsAsOpsUser(session, reviews = listOf(), escalatedAt = ESCALATED_AT)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `escalate — marks the audit as having escalated items`() {
        val dbReview = buildReviewMock(session)
        val capturedFlags = mutableListOf<Boolean>()
        every { dbAudit.setHasEscalatedItems(any(), any()) } answers {
            capturedFlags.add(args[1] as Boolean)
        }

        manager.escalateReviewsAsOpsUser(session, reviews = listOf(dbReview), escalatedAt = ESCALATED_AT)

        assertThat(capturedFlags).containsExactly(true)
    }

    @Test
    fun `escalate — marks the audit once when multiple items belong to the same audit`() {
        val reviews = buildReviewMocks(session, count = 3)
        val capturedFlags = mutableListOf<Boolean>()
        every { dbAudit.setHasEscalatedItems(any(), any()) } answers {
            capturedFlags.add(args[1] as Boolean)
        }

        manager.escalateReviewsAsOpsUser(session, reviews = reviews, escalatedAt = ESCALATED_AT)

        assertThat(capturedFlags).containsExactly(true)
    }

    @Test
    fun `escalate — throws when items span more than one audit`() {
        val otherAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val otherAudit = mockk<DbMsrpReviewAudit> { every { token } returns otherAuditToken }
        val review1 = buildReviewMock(session)
        val review2 = buildReviewMock(session, auditToken = otherAuditToken, dbAudit = otherAudit)

        assertThatThrownBy {
            manager.escalateReviewsAsOpsUser(
                session,
                reviews = listOf(review1, review2),
                escalatedAt = ESCALATED_AT,
            )
        }.isIllegalStateException()
    }

    @Test
    fun `de-escalate — does nothing when the list is empty`() {
        assertThatCode {
            manager.deEscalateReviewsAsOpsUser(
                session = session,
                reviews = listOf(),
                deEscalatedAt = DE_ESCALATED_AT,
                deEscalatedByUserToken = deEscalatedByToken,
                updatedByOpsUserToken = updatedByOpsToken,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `de-escalate — clears the audit flag when no escalated items remain`() {
        val dbReview = buildReviewMock(session)
        val capturedFlags = mutableListOf<Boolean>()
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 0L
        every { dbAudit.setHasEscalatedItems(any(), any()) } answers {
            capturedFlags.add(args[1] as Boolean)
        }

        manager.deEscalateReviewsAsOpsUser(
            session = session,
            reviews = listOf(dbReview),
            deEscalatedAt = DE_ESCALATED_AT,
            deEscalatedByUserToken = deEscalatedByToken,
            updatedByOpsUserToken = updatedByOpsToken,
        )

        assertThat(capturedFlags).containsExactly(false)
    }

    @Test
    fun `de-escalate — clears the audit flag after de-escalating multiple items when none remain escalated`() {
        val reviews = buildReviewMocks(session, count = 3)
        val capturedFlags = mutableListOf<Boolean>()
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 0L
        every { dbAudit.setHasEscalatedItems(any(), any()) } answers {
            capturedFlags.add(args[1] as Boolean)
        }

        manager.deEscalateReviewsAsOpsUser(
            session = session,
            reviews = reviews,
            deEscalatedAt = DE_ESCALATED_AT,
            deEscalatedByUserToken = deEscalatedByToken,
            updatedByOpsUserToken = updatedByOpsToken,
        )

        assertThat(capturedFlags).containsExactly(false)
    }

    @Test
    fun `de-escalate — preserves the audit flag when other escalated items still remain`() {
        val dbReview = buildReviewMock(session)
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 2L

        assertThatCode {
            manager.deEscalateReviewsAsOpsUser(
                session = session,
                reviews = listOf(dbReview),
                deEscalatedAt = DE_ESCALATED_AT,
                deEscalatedByUserToken = deEscalatedByToken,
                updatedByOpsUserToken = updatedByOpsToken,
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `de-escalate — throws when items span more than one audit`() {
        val otherAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val otherAudit = mockk<DbMsrpReviewAudit> { every { token } returns otherAuditToken }
        val review1 = buildReviewMock(session)
        val review2 = buildReviewMock(session, auditToken = otherAuditToken, dbAudit = otherAudit)

        assertThatThrownBy {
            manager.deEscalateReviewsAsOpsUser(
                session = session,
                reviews = listOf(review1, review2),
                deEscalatedAt = DE_ESCALATED_AT,
                deEscalatedByUserToken = deEscalatedByToken,
                updatedByOpsUserToken = updatedByOpsToken,
            )
        }.isIllegalStateException()
    }

    private fun buildReviewMock(
        session: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT> = this.auditToken,
        dbAudit: DbMsrpReviewAudit = this.dbAudit,
    ): DbMsrpReviewItem {
        session.hashCode()
        return mockk<DbMsrpReviewItem>(relaxed = true) {
            every { this@mockk.auditToken } returns auditToken
            every { audit } returns dbAudit
        }
    }

    private fun buildReviewMocks(
        session: WriteSession,
        count: Int,
        auditToken: Token<MSRP_REVIEW_AUDIT> = this.auditToken,
        dbAudit: DbMsrpReviewAudit = this.dbAudit,
    ): List<DbMsrpReviewItem> {
        session.hashCode()
        return List(count) {
            mockk<DbMsrpReviewItem>(relaxed = true) {
                every { this@mockk.auditToken } returns auditToken
                every { audit } returns dbAudit
            }
        }
    }
}
