package com.faire.catalogs.persistence.pricing_parity
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbMsrpReviewAuditTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var auditFactory: DbMsrpReviewAudit.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `audit round-trips through Yawn criteria with all fields equal`() {
        transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, dbAudit.token)
            }.uniqueResult()!!

            assertThat(dbLoaded.token).isEqualTo(dbAudit.token)
            assertThat(dbLoaded.brandToken).isEqualTo(brand.token)
            assertThat(dbLoaded.state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(dbLoaded.isPaused).isFalse()
            assertThat(dbLoaded.reviewsCompletedAt).isNull()
            assertThat(dbLoaded.readyForBrandAt).isNull()
            assertThat(dbLoaded.isCreatedAtInitialized()).isTrue()
            assertThat(dbLoaded.isUpdatedAtInitialized()).isTrue()
        }
    }

    @Test
    fun `transitionState applies and persists new valid state`() {
        transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)
            session.flush()
            session.clear()

            val dbAuditToUpdate = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, dbAudit.token)
            }.uniqueResult()!!
            dbAuditToUpdate.transitionState(session, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, dbAudit.token)
            }.uniqueResult()!!
            assertThat(dbLoaded.state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        }
    }

    @Test
    fun `transitionState throws for an illegal edge`() {
        transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)

            assertThrows<IllegalStateException> {
                dbAudit.transitionState(session, MsrpReviewAuditState.READY_FOR_BRAND)
            }
        }
    }

    @Test
    fun `state enum round-trips through every lifecycle value via transitionState`() {
        transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)
            session.flush()
            session.clear()

            for (newState in listOf(
                MsrpReviewAuditState.IN_SECONDARY_REVIEW,
                MsrpReviewAuditState.REVIEWS_COMPLETED,
                MsrpReviewAuditState.READY_FOR_BRAND,
            )) {
                val dbToUpdate = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                    addEq(audit.token, dbAudit.token)
                }.uniqueResult()!!
                dbToUpdate.transitionState(session, newState)
                session.flush()
                session.clear()

                val dbLoaded = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                    addEq(audit.token, dbAudit.token)
                }.uniqueResult()!!
                assertThat(dbLoaded.state).isEqualTo(newState)
            }
        }
    }

    @Test
    fun `mutable lifecycle fields persist after save`() {
        val reviewsCompletedAt = DateTime.parse("2026-05-14T12:00:00Z")
        val readyForBrandAt = DateTime.parse("2026-05-15T12:00:00Z")

        transactor.callPrimary { session ->
            val dbAudit = auditFactory.create(session = session, brandToken = brand.token)
            session.flush()
            session.clear()

            val dbToUpdate = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, dbAudit.token)
            }.uniqueResult()!!
            dbToUpdate.isPaused = true
            dbToUpdate.reviewsCompletedAt = reviewsCompletedAt
            dbToUpdate.readyForBrandAt = readyForBrandAt
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, dbAudit.token)
            }.uniqueResult()!!
            assertThat(dbLoaded.isPaused).isTrue()
            assertThat(dbLoaded.reviewsCompletedAt).isEqualTo(reviewsCompletedAt)
            assertThat(dbLoaded.readyForBrandAt).isEqualTo(readyForBrandAt)
        }
    }
}
