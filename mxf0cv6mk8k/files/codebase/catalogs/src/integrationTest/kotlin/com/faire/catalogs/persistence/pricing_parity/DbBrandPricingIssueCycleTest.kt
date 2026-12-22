package com.faire.catalogs.persistence.pricing_parity

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycleTable
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val WINDOW_START = DateTime.parse("2026-01-15T12:00:00Z")
private val COMPUTED_AT = DateTime.parse("2026-01-15T12:05:00Z")
private val FIRST_INGESTION = DateTime.parse("2026-01-10T08:00:00Z")
private val LAST_INGESTION = DateTime.parse("2026-01-14T18:00:00Z")
private val FIRST_CAPTURE_AT = DateTime.parse("2026-01-11T09:00:00Z")
private val LAST_CAPTURE_AT = DateTime.parse("2026-01-14T17:00:00Z")
private val WINDOW_END = DateTime.parse("2026-02-14T12:00:00Z")
private val LATER_WINDOW_START = DateTime.parse("2026-03-01T12:00:00Z")
private val LATER_COMPUTED_AT = DateTime.parse("2026-03-01T12:05:00Z")
private val COOLDOWN_BLOCK_EXPIRES_AT = DateTime.parse("2026-01-29T12:00:00Z")
private const val SOURCE_AUDIT_TOKEN = "mra_testhistory1"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbBrandPricingIssueCycleTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Test
    fun `open cycle round-trips through Yawn`() {
        val cycleBrandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = PricingProgram.WSP_ENFORCEMENT,
                windowStart = WINDOW_START,
                computedAt = COMPUTED_AT,
                sourceAuditToken = SOURCE_AUDIT_TOKEN,
                firstIngestion = FIRST_INGESTION,
                lastIngestion = LAST_INGESTION,
                firstCaptureAt = FIRST_CAPTURE_AT,
                lastCaptureAt = LAST_CAPTURE_AT,
            )
            dbCycle.metadata = BrandPricingIssueCycleMetadata(lastScannedAt = COMPUTED_AT)
            dbCycle.actionDeadlineAt = WINDOW_END
            session.update(dbCycle)
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
                addEq(cycles.token, dbCycle.token)
            }.uniqueResult()!!

            with(dbLoaded) {
                assertThat(token).isEqualTo(dbCycle.token)
                assertThat(brandToken).isEqualTo(cycleBrandToken)
                assertThat(program).isEqualTo(PricingProgram.WSP_ENFORCEMENT)
                assertThat(windowStart).isEqualTo(WINDOW_START)
                assertThat(windowEnd).isNull()
                assertThat(closeReason).isNull()
                assertThat(cooldownStartsAt).isNull()
                assertThat(actionDeadlineAt).isEqualTo(WINDOW_END)
                assertThat(countAsViolation).isFalse()
                assertThat(sourceAuditToken).isEqualTo(SOURCE_AUDIT_TOKEN)
                assertThat(firstIngestion).isEqualTo(FIRST_INGESTION)
                assertThat(lastIngestion).isEqualTo(LAST_INGESTION)
                assertThat(firstCaptureAt).isEqualTo(FIRST_CAPTURE_AT)
                assertThat(lastCaptureAt).isEqualTo(LAST_CAPTURE_AT)
                assertThat(computedAt).isEqualTo(COMPUTED_AT)
                assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata(lastScannedAt = COMPUTED_AT))
            }

            val history = BrandPricingIssueCycleQueries.findRefreshHistoryByBrandToken(
                session = session,
                brandToken = cycleBrandToken,
                maxResults = 10,
            ).single()
            with(history) {
                assertThat(program).isEqualTo(PricingProgram.WSP_ENFORCEMENT)
                assertThat(windowStart).isEqualTo(WINDOW_START)
                assertThat(windowEnd).isNull()
                assertThat(countAsViolation).isFalse()
                assertThat(sourceAuditToken).isEqualTo(SOURCE_AUDIT_TOKEN)
                assertThat(firstCaptureAt).isEqualTo(FIRST_CAPTURE_AT)
                assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata(lastScannedAt = COMPUTED_AT))
            }
        }
    }

    @Test
    fun `metadata cooldownBlockExpiresAt round-trips through the JSON column`() {
        val cycleBrandToken = Token.generate<BRAND>()
        val metadata = BrandPricingIssueCycleMetadata(
            lastScannedAt = COMPUTED_AT,
            cooldownBlockExpiresAt = COOLDOWN_BLOCK_EXPIRES_AT,
        )

        transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = PricingProgram.WSP_ENFORCEMENT,
                windowStart = WINDOW_START,
                computedAt = COMPUTED_AT,
                metadata = metadata,
            )
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
                addEq(cycles.token, dbCycle.token)
            }.uniqueResult()!!

            with(dbLoaded.metadata) {
                val restoredExpiresAt = cooldownBlockExpiresAt!!
                assertThat(lastScannedAt).isEqualTo(COMPUTED_AT)
                assertThat(restoredExpiresAt.isEqual(COOLDOWN_BLOCK_EXPIRES_AT)).isTrue()
            }
        }
    }

    @Test
    fun `second open cycle for the same brand is rejected until the first is closed`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = PricingProgram.WSP_ENFORCEMENT,
                windowStart = WINDOW_START,
                computedAt = COMPUTED_AT,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                cycleFactory.create(
                    session = session,
                    brandToken = brandToken,
                    program = PricingProgram.MSRP_ENFORCEMENT,
                    windowStart = LATER_WINDOW_START,
                    computedAt = LATER_COMPUTED_AT,
                )
            }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()

        transactor.callPrimary { session ->
            val dbOpen = session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
                addEq(cycles.brandToken, brandToken)
                addIsNull(cycles.windowEnd)
            }.uniqueResult()!!
            dbOpen.windowEnd = WINDOW_END
            dbOpen.closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
            session.update(dbOpen)
        }

        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = LATER_WINDOW_START,
                computedAt = LATER_COMPUTED_AT,
            )
        }
    }

    @Test
    fun `audit metadata and INVALIDATED close reason round-trip`() {
        val cycleBrandToken = Token.generate<BRAND>()
        val audit = mapOf("batchSeq" to "2", "issues" to "473")

        transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = WINDOW_START,
                computedAt = COMPUTED_AT,
            )
            dbCycle.windowEnd = WINDOW_END
            dbCycle.closeReason = BrandPricingIssueCycleCloseReason.INVALIDATED
            dbCycle.metadata = BrandPricingIssueCycleMetadata(audit = audit)
            session.update(dbCycle)
            session.flush()
            session.clear()

            val dbLoaded = session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
                addEq(cycles.token, dbCycle.token)
            }.uniqueResult()!!
            assertThat(dbLoaded.closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.INVALIDATED)
            assertThat(dbLoaded.metadata.audit).isEqualTo(audit)
        }
    }

    @Test
    fun `existsByBrandProgramAndWindowStart and findByBrandTokenAndPrograms filter as expected`() {
        val cycleBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            val dbWsp = cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = PricingProgram.WSP_ENFORCEMENT,
                windowStart = WINDOW_START,
                computedAt = COMPUTED_AT,
            )
            dbWsp.windowEnd = WINDOW_END
            session.update(dbWsp)
        }
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = LATER_WINDOW_START,
                computedAt = LATER_COMPUTED_AT,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandPricingIssueCycleQueries.existsByBrandProgramAndWindowStart(
                    session = session,
                    brandToken = cycleBrandToken,
                    program = PricingProgram.WSP_ENFORCEMENT,
                    windowStart = WINDOW_START,
                ),
            ).isTrue()
            assertThat(
                BrandPricingIssueCycleQueries.existsByBrandProgramAndWindowStart(
                    session = session,
                    brandToken = cycleBrandToken,
                    program = PricingProgram.MSRP_ENFORCEMENT,
                    windowStart = WINDOW_START,
                ),
            ).isFalse()

            val dbMsrpCycles = BrandPricingIssueCycleQueries.findByBrandTokenAndPrograms(
                session = session,
                brandToken = cycleBrandToken,
                programs = setOf(PricingProgram.MSRP_ENFORCEMENT, PricingProgram.AMAZON_ENFORCEMENT),
                maxResults = 10,
            )
            assertThat(dbMsrpCycles).hasSize(1)
            assertThat(dbMsrpCycles.single().program).isEqualTo(PricingProgram.MSRP_ENFORCEMENT)
        }
    }

    @Test
    fun `findOpenWindowStartsWithActionDeadlineByProgram returns the program's open cycles that have a stored deadline`() {
        val msrpBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            createCycle(session, msrpBrandToken, PricingProgram.MSRP_ENFORCEMENT, actionDeadlineAt = WINDOW_END)
            createCycle(session, Token.generate(), PricingProgram.AMAZON_ENFORCEMENT, actionDeadlineAt = WINDOW_END)
            createCycle(session, Token.generate(), PricingProgram.MSRP_ENFORCEMENT, actionDeadlineAt = null)
            createCycle(
                session = session,
                brandToken = Token.generate(),
                program = PricingProgram.MSRP_ENFORCEMENT,
                actionDeadlineAt = WINDOW_END,
                windowEnd = WINDOW_END,
            )
        }

        val rows = transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findOpenWindowStartsWithActionDeadlineByProgram(
                session = session,
                program = PricingProgram.MSRP_ENFORCEMENT,
            )
        }

        assertThat(rows).containsExactly(
            BrandPricingIssueCycleQueries.OpenCycleWindowStartRow(
                brandToken = msrpBrandToken,
                windowStart = WINDOW_START,
            ),
        )
    }

    private fun createCycle(
        session: WriteSession,
        brandToken: Token<BRAND>,
        program: PricingProgram,
        actionDeadlineAt: DateTime?,
        windowEnd: DateTime? = null,
    ) {
        cycleFactory.create(
            session = session,
            brandToken = brandToken,
            program = program,
            windowStart = WINDOW_START,
            computedAt = COMPUTED_AT,
            windowEnd = windowEnd,
            actionDeadlineAt = actionDeadlineAt,
        )
    }
}
