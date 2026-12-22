package com.faire.catalogs.pricing_parity.downrank

import com.faire.api.isIllegalArgumentException
import com.faire.api.isInstanceOf
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.queries.PricingDownrankProductSignalQueries
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalCandidate
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalSource
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPartialFailureException
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPlan
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncResult
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val T1 = DateTime.parse("2026-12-10T16:00:00.000Z")
private val T2 = DateTime.parse("2026-12-11T16:00:00.000Z")
private val T3 = DateTime.parse("2026-12-12T16:00:00.000Z")
private val T4 = DateTime.parse("2026-12-13T16:00:00.000Z")
private val SECONDARY_SIGNAL = PricingDownrankSignal("LOW_MARGIN")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingDownrankSyncServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var syncService: PricingDownrankSyncService

    @Inject
    private lateinit var signalFactory: DbPricingDownrankProductSignal.Factory

    private val writer = FakePricingDownrankScoreWriter()

    @Test
    fun `unchanged refresh uses current primary scores and does not restore lifted products`() {
        val brand = Token.generate<BRAND>()
        val raised = Token.generate<PRODUCT>()
        val lifted = Token.generate<PRODUCT>()
        val source = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal("LOW_MARGIN"),
            initialCandidates = listOf(
                PricingDownrankSignalCandidate(raised, brand, 40L),
                PricingDownrankSignalCandidate(lifted, brand, 40L),
            ),
        )
        runSync(listOf(source), now = T1)
        val stalePlan = transactor.callReplicaReadOnly { session ->
            syncService.computePlan(session = session, sources = listOf(source), now = T2)
        }

        source.setCandidates(listOf(PricingDownrankSignalCandidate(raised, brand, 80L)))
        runSync(listOf(source), now = T3)
        syncService.applyPlan(stalePlan, writer)

        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(raised to 80L, lifted to PricingDownrankScores.LIFTED_SCORE),
        )
    }

    @Test
    fun `single signal flags products, preserves firstFlaggedAt, refreshes TTL, lifts to 0, and resets on re-flag`() {
        val brandToken = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(
                PricingDownrankSignalCandidate(productA, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
                PricingDownrankSignalCandidate(productB, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
            ),
        )

        val run1 = runSync(listOf(msrpSource), now = T1)
        assertThat(run1.writtenActiveScoresByProductToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(productA to 99L, productB to 99L),
        )
        assertThat(run1.writtenLiftedProductTokens).isEmpty()
        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(productA to 99L, productB to 99L),
        )

        val run2 = runSync(listOf(msrpSource), now = T2)
        assertThat(run2.writtenActiveScoresByProductToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(productA to 99L, productB to 99L),
        )
        assertThat(writer.writeCalls()).hasSize(2)
        assertThat(loadSignalRow(productA, PricingDownrankSignal.EGREGIOUS_MSRP)!!.firstFlaggedAt).isEqualTo(T1)

        msrpSource.setCandidates(
            listOf(PricingDownrankSignalCandidate(productA, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE)),
        )
        val run3 = runSync(listOf(msrpSource), now = T3)
        with(run3) {
            assertThat(writtenActiveScoresByProductToken).containsExactlyEntriesOf(mapOf(productA to 99L))
            assertThat(writtenLiftedProductTokens).containsExactly(productB)
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(productA to 99L, productB to PricingDownrankScores.LIFTED_SCORE),
        )
        assertThat(loadSignalRow(productB, PricingDownrankSignal.EGREGIOUS_MSRP)).isNull()

        msrpSource.setCandidates(
            listOf(
                PricingDownrankSignalCandidate(productA, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
                PricingDownrankSignalCandidate(productB, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
            ),
        )
        runSync(listOf(msrpSource), now = T4)
        assertThat(loadSignalRow(productA, PricingDownrankSignal.EGREGIOUS_MSRP)!!.firstFlaggedAt).isEqualTo(T1)
        assertThat(loadSignalRow(productB, PricingDownrankSignal.EGREGIOUS_MSRP)!!.firstFlaggedAt).isEqualTo(T4)
    }

    @Test
    fun `multi-signal combines max score and does not lift until every signal clears`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 99L)),
        )
        val secondarySource = FakePricingDownrankSignalSource(
            signal = SECONDARY_SIGNAL,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 50L)),
        )

        runSync(listOf(msrpSource, secondarySource), now = T1)
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to 99L))
        assertThat(loadSignalRows(productToken).map { it.downrankSignal }).containsExactlyInAnyOrder(
            PricingDownrankSignal.EGREGIOUS_MSRP,
            SECONDARY_SIGNAL,
        )

        msrpSource.setCandidates(listOf())
        val afterMsrpCleared = runSync(listOf(msrpSource, secondarySource), now = T2)
        with(afterMsrpCleared) {
            assertThat(writtenActiveScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 50L))
            assertThat(writtenLiftedProductTokens).isEmpty()
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to 50L))
        assertThat(loadSignalRows(productToken).map { it.downrankSignal }).containsExactly(SECONDARY_SIGNAL)
        assertThat(loadSignalRow(productToken, SECONDARY_SIGNAL)!!.firstFlaggedAt).isEqualTo(T1)

        secondarySource.setCandidates(listOf())
        val afterAllCleared = runSync(listOf(msrpSource, secondarySource), now = T3)
        with(afterAllCleared) {
            assertThat(writtenActiveScoresByProductToken).isEmpty()
            assertThat(writtenLiftedProductTokens).containsExactly(productToken)
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to PricingDownrankScores.LIFTED_SCORE))
        assertThat(loadSignalRows(productToken)).isEmpty()
    }

    @Test
    fun `partial lift failure throws without silent success, retains failed lift row, and succeeds on retry`() {
        val brandToken = Token.generate<BRAND>()
        val productSucceededLift = Token.generate<PRODUCT>()
        val productFailedLift = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(
                PricingDownrankSignalCandidate(productSucceededLift, brandToken, 99L),
                PricingDownrankSignalCandidate(productFailedLift, brandToken, 99L),
            ),
        )
        runSync(listOf(msrpSource), now = T1)

        msrpSource.setCandidates(listOf())
        writer.failNextProducts(setOf(productFailedLift))

        assertThatThrownBy {
            runSync(listOf(msrpSource), now = T2)
        }.isInstanceOf<PricingDownrankSyncPartialFailureException>()
            .satisfies({ thrown ->
                val partial = thrown as PricingDownrankSyncPartialFailureException
                assertThat(partial.failedProductTokens).containsExactly(productFailedLift)
                assertThat(partial.result.deletedSignalRowCount).isEqualTo(1)
                assertThat(partial.result.writtenLiftedProductTokens).containsExactly(productSucceededLift)
            })

        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                productSucceededLift to PricingDownrankScores.LIFTED_SCORE,
                productFailedLift to 99L,
            ),
        )
        assertThat(loadSignalRow(productSucceededLift, PricingDownrankSignal.EGREGIOUS_MSRP)).isNull()
        assertThat(loadSignalRow(productFailedLift, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()

        val retryResult = runSync(listOf(msrpSource), now = T3)
        with(retryResult) {
            assertThat(writtenActiveScoresByProductToken).isEmpty()
            assertThat(writtenLiftedProductTokens).containsExactly(productFailedLift)
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                productSucceededLift to PricingDownrankScores.LIFTED_SCORE,
                productFailedLift to PricingDownrankScores.LIFTED_SCORE,
            ),
        )
        assertThat(loadSignalRow(productFailedLift, PricingDownrankSignal.EGREGIOUS_MSRP)).isNull()
    }

    @Test
    fun `partial active write that throws before completion is safely lifted on retry if product stops qualifying`() {
        val brandToken = Token.generate<BRAND>()
        val newProduct = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(PricingDownrankSignalCandidate(newProduct, brandToken, 99L)),
        )
        writer.throwOnNextWrite(applyActiveWritesBeforeThrow = true) {
            IllegalStateException("Simulated partial Dynamo batch failure")
        }

        assertThatThrownBy {
            runSync(listOf(msrpSource), now = T1)
        }.isInstanceOf<IllegalStateException>()
            .hasMessage("Simulated partial Dynamo batch failure")

        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(newProduct to 99L))
        assertThat(loadSignalRow(newProduct, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()

        msrpSource.setCandidates(listOf())
        val retryResult = runSync(listOf(msrpSource), now = T2)
        with(retryResult) {
            assertThat(writtenActiveScoresByProductToken).isEmpty()
            assertThat(writtenLiftedProductTokens).containsExactly(newProduct)
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(newProduct to PricingDownrankScores.LIFTED_SCORE))
        assertThat(loadSignalRow(newProduct, PricingDownrankSignal.EGREGIOUS_MSRP)).isNull()
    }

    @Test
    fun `stale plan does not delete or lift a signal row that was concurrently replaced on primary`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 99L)),
        )
        runSync(listOf(msrpSource), now = T1)

        msrpSource.setCandidates(listOf())
        val stalePlan = computePlan(listOf(msrpSource), now = T2)
        assertThat(stalePlan.liftedProductTokens).containsExactly(productToken)

        transactor.callPrimary { session ->
            val dbOld = PricingDownrankProductSignalQueries.findByProductToken(session, productToken).single()
            session.delete(dbOld)
        }
        val reflaggedRowId = transactor.callPrimary { session ->
            signalFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                downrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = 99L,
                firstFlaggedAt = T3,
            ).id
        }

        val staleApply = syncService.applyPlan(stalePlan, writer)
        with(staleApply) {
            assertThat(writtenLiftedProductTokens).isEmpty()
            assertThat(writtenActiveScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 99L))
            assertThat(deletedSignalRowCount).isEqualTo(0)
        }
        val dbSurviving = loadSignalRow(productToken, PricingDownrankSignal.EGREGIOUS_MSRP)!!
        assertThat(dbSurviving.id).isEqualTo(reflaggedRowId)
        assertThat(dbSurviving.firstFlaggedAt).isEqualTo(T3)
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to 99L))
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `preserves changed signal rows and repairs the lift or reports failure`(failRepair: Boolean) {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val secondarySource = FakePricingDownrankSignalSource(
            signal = SECONDARY_SIGNAL,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 50L)),
        )
        runSync(listOf(secondarySource), now = T1)

        val repairCause = IllegalStateException("corrective sink write failed")
        secondarySource.setCandidates(listOf())
        writer.setOnWriteHook {
            transactor.callPrimary { session ->
                val dbRow = PricingDownrankProductSignalQueries.findByProductToken(session, productToken).single()
                dbRow.updateScoreAndBrand(score = 80L, brandToken = brandToken)
                session.update(dbRow)
            }
            if (failRepair) {
                writer.failNextProducts(setOf(productToken), cause = repairCause)
            }
        }

        if (failRepair) {
            assertThatThrownBy {
                runSync(listOf(secondarySource), now = T2)
            }.isInstanceOf<PricingDownrankSyncPartialFailureException>()
                .hasCause(repairCause)
                .satisfies({ thrown ->
                    val failure = thrown as PricingDownrankSyncPartialFailureException
                    assertThat(failure.failedProductTokens).containsExactly(productToken)
                    assertThat(failure.result.writtenActiveScoresByProductToken).isEmpty()
                    assertThat(failure.result.writtenLiftedProductTokens).isEmpty()
                })
            assertThat(writer.currentScores()).containsExactlyEntriesOf(
                mapOf(productToken to PricingDownrankScores.LIFTED_SCORE),
            )
            secondarySource.setCandidates(listOf(PricingDownrankSignalCandidate(productToken, brandToken, 80L)))
            runSync(listOf(secondarySource), now = T3)
        } else {
            val result = runSync(listOf(secondarySource), now = T2)
            assertThat(result.deletedSignalRowCount).isEqualTo(0)
            assertThat(result.writtenActiveScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 80L))
            assertThat(result.writtenLiftedProductTokens).isEmpty()
        }
        val dbSurviving = loadSignalRow(productToken, SECONDARY_SIGNAL)!!
        assertThat(dbSurviving.score).isEqualTo(80L)
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to 80L))
    }

    @Test
    fun `stale plan does not emit score 0 lift when another signal appeared on primary after computePlan`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 99L)),
        )
        runSync(listOf(msrpSource), now = T1)

        msrpSource.setCandidates(listOf())
        val stalePlan = computePlan(listOf(msrpSource), now = T2)
        assertThat(stalePlan.liftedProductTokens).containsExactly(productToken)

        transactor.callPrimary { session ->
            signalFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                downrankSignal = SECONDARY_SIGNAL,
                score = 60L,
                firstFlaggedAt = T2,
            )
        }

        val applied = syncService.applyPlan(stalePlan, writer)
        with(applied) {
            assertThat(writtenActiveScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 60L))
            assertThat(writtenLiftedProductTokens).isEmpty()
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(writer.currentScores()).containsExactlyEntriesOf(mapOf(productToken to 60L))
        assertThat(loadSignalRows(productToken).map { it.downrankSignal }).containsExactly(SECONDARY_SIGNAL)
    }

    @Test
    fun `rejects empty source list and duplicate signal sources without modifying state`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(PricingDownrankSignalCandidate(productToken, brandToken, 99L)),
        )
        runSync(listOf(msrpSource), now = T1)

        assertThatThrownBy {
            computePlan(listOf(), now = T2)
        }.isIllegalArgumentException("At least one PricingDownrankSignalSource is required")

        val duplicateMsrpSource = FakePricingDownrankSignalSource(signal = PricingDownrankSignal.EGREGIOUS_MSRP)
        assertThatThrownBy {
            computePlan(listOf(msrpSource, duplicateMsrpSource), now = T2)
        }.isIllegalArgumentException("Duplicate PricingDownrankSignalSource registered for signal EGREGIOUS_MSRP")

        assertThat(loadSignalRow(productToken, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()
    }

    @Test
    fun `brand-scoped sync only reconciles requested brands and empty brand set is a no-op`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val msrpSource = FakePricingDownrankSignalSource(
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            initialCandidates = listOf(
                PricingDownrankSignalCandidate(productA, brandA, 99L),
                PricingDownrankSignalCandidate(productB, brandB, 99L),
            ),
        )
        runSync(listOf(msrpSource), now = T1)

        msrpSource.setCandidates(listOf())
        val emptyBrandResult = runSync(listOf(msrpSource), now = T2, brandTokens = setOf())
        assertThat(emptyBrandResult.writtenActiveScoresByProductToken).isEmpty()
        assertThat(emptyBrandResult.writtenLiftedProductTokens).isEmpty()
        assertThat(loadSignalRow(productA, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()
        assertThat(loadSignalRow(productB, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()

        val brandAResult = runSync(listOf(msrpSource), now = T3, brandTokens = setOf(brandA))
        with(brandAResult) {
            assertThat(writtenActiveScoresByProductToken).isEmpty()
            assertThat(writtenLiftedProductTokens).containsExactly(productA)
            assertThat(deletedSignalRowCount).isEqualTo(1)
        }
        assertThat(loadSignalRow(productA, PricingDownrankSignal.EGREGIOUS_MSRP)).isNull()
        assertThat(loadSignalRow(productB, PricingDownrankSignal.EGREGIOUS_MSRP)).isNotNull()
        assertThat(writer.currentScores()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                productA to PricingDownrankScores.LIFTED_SCORE,
                productB to 99L,
            ),
        )
    }

    private fun computePlan(
        sources: List<PricingDownrankSignalSource>,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): PricingDownrankSyncPlan {
        return transactor.callReplicaReadOnly { session ->
            syncService.computePlan(
                session = session,
                sources = sources,
                now = now,
                brandTokens = brandTokens,
            )
        }
    }

    private fun runSync(
        sources: List<PricingDownrankSignalSource>,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): PricingDownrankSyncResult {
        val plan = computePlan(sources = sources, now = now, brandTokens = brandTokens)
        return syncService.applyPlan(plan = plan, writer = writer)
    }

    private fun loadSignalRows(productToken: Token<PRODUCT>): List<SignalRowSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            PricingDownrankProductSignalQueries.findByProductToken(session, productToken).map { row ->
                SignalRowSnapshot(
                    id = row.id,
                    downrankSignal = row.downrankSignal,
                    score = row.score,
                    firstFlaggedAt = row.firstFlaggedAt,
                )
            }
        }
    }

    private fun loadSignalRow(
        productToken: Token<PRODUCT>,
        signal: PricingDownrankSignal,
    ): SignalRowSnapshot? {
        return loadSignalRows(productToken).singleOrNull { it.downrankSignal == signal }
    }
}

private data class SignalRowSnapshot(
    val id: Id<DbPricingDownrankProductSignal>,
    val downrankSignal: PricingDownrankSignal,
    val score: Long,
    val firstFlaggedAt: DateTime,
)
