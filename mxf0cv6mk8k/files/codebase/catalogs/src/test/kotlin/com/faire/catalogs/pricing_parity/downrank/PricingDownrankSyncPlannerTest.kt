package com.faire.catalogs.pricing_parity.downrank

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.pricing_parity.downrank.service.ExistingDownrankSignalSnapshot
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalCandidate
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPlanner
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val T1 = DateTime.parse("2026-12-10T16:00:00.000Z")
private val T2 = DateTime.parse("2026-12-11T16:00:00.000Z")
private val SECONDARY_SIGNAL = PricingDownrankSignal("LOW_MARGIN")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingDownrankSyncPlannerTest {

    @ParameterizedTest
    @ValueSource(longs = [-1L, 0L, 100L, 101L])
    fun `candidate rejects scores outside 1 to 99`(invalidScore: Long) {
        assertThatThrownBy {
            PricingDownrankSignalCandidate(
                productToken = Token.generate<PRODUCT>(),
                brandToken = Token.generate<BRAND>(),
                score = invalidScore,
            )
        }.isIllegalArgumentException(
            "Active downrank score must be between 1 and 99. Was $invalidScore",
        )
    }

    @ParameterizedTest
    @ValueSource(longs = [1L, 50L, 99L])
    fun `candidate accepts scores within 1 to 99`(validScore: Long) {
        val candidate = PricingDownrankSignalCandidate(
            productToken = Token.generate<PRODUCT>(),
            brandToken = Token.generate<BRAND>(),
            score = validScore,
        )
        assertThat(candidate.score).isEqualTo(validScore)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " ", "egregious_msrp", "1SIGNAL", "BAD-SIGNAL"])
    fun `signal rejects invalid identifiers`(invalidId: String) {
        assertThatThrownBy {
            PricingDownrankSignal(invalidId)
        }.isIllegalArgumentException("Invalid downrank signal id: $invalidId")
    }

    @Test
    fun `rejects empty incoming signals map to prevent accidental clearing`() {
        val existing = listOf(
            snapshot(
                productToken = Token.generate<PRODUCT>(),
                brandToken = Token.generate<BRAND>(),
                signal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
                firstFlaggedAt = T1,
            ),
        )

        assertThatThrownBy {
            PricingDownrankSyncPlanner.plan(
                existingRows = existing,
                incomingBySignal = mapOf(),
                now = T2,
            )
        }.isIllegalArgumentException("At least one PricingDownrankSignalSource must be evaluated")
    }

    @Test
    fun `rejects egregious MSRP scores other than fixed 99`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            PricingDownrankSyncPlanner.plan(
                existingRows = listOf(),
                incomingBySignal = mapOf(
                    PricingDownrankSignal.EGREGIOUS_MSRP to listOf(
                        PricingDownrankSignalCandidate(
                            productToken = productToken,
                            brandToken = brandToken,
                            score = 50L,
                        ),
                    ),
                ),
                now = T1,
            )
        }.isIllegalArgumentException("Egregious MSRP downrank score must be 99. Was 50")
    }

    @Test
    fun `single signal flags new products, preserves firstFlaggedAt, and detects drop-outs`() {
        val brandToken = Token.generate<BRAND>()
        val keptProduct = Token.generate<PRODUCT>()
        val droppedProduct = Token.generate<PRODUCT>()
        val addedProduct = Token.generate<PRODUCT>()
        val droppedRow = snapshot(
            productToken = droppedProduct,
            brandToken = brandToken,
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
            firstFlaggedAt = T1,
            version = 3L,
        )
        val keptRow = snapshot(
            productToken = keptProduct,
            brandToken = brandToken,
            signal = PricingDownrankSignal.EGREGIOUS_MSRP,
            score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
            firstFlaggedAt = T1,
        )

        val plan = PricingDownrankSyncPlanner.plan(
            existingRows = listOf(keptRow, droppedRow),
            incomingBySignal = mapOf(
                PricingDownrankSignal.EGREGIOUS_MSRP to listOf(
                    PricingDownrankSignalCandidate(keptProduct, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
                    PricingDownrankSignalCandidate(addedProduct, brandToken, PricingDownrankScores.EGREGIOUS_MSRP_SCORE),
                ),
            ),
            now = T2,
        )

        with(plan) {
            assertThat(activeScoresByProductToken).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    keptProduct to 99L,
                    addedProduct to 99L,
                ),
            )
            assertThat(liftedProductTokens).containsExactly(droppedProduct)
            assertThat(addedProductTokens).containsExactly(addedProduct)
            assertThat(previousActiveProductCount).isEqualTo(2)
            assertThat(activeProductCountBySignal).containsExactlyEntriesOf(
                mapOf(PricingDownrankSignal.EGREGIOUS_MSRP to 2),
            )
            assertThat(upserts).hasSize(1)
            assertThat(upserts.single().productToken).isEqualTo(addedProduct)
            assertThat(upserts.single().firstFlaggedAt).isEqualTo(T2)
            assertThat(drops).hasSize(1)
            assertThat(drops.single().id).isEqualTo(droppedRow.id)
            assertThat(drops.single().version).isEqualTo(3L)
        }
    }

    @Test
    fun `multi-signal combines by max score and keeps product active when only one signal clears`() {
        val brandToken = Token.generate<BRAND>()
        val bothSignalsProduct = Token.generate<PRODUCT>()
        val msrpClearedProduct = Token.generate<PRODUCT>()
        val bothClearedProduct = Token.generate<PRODUCT>()

        val existing = listOf(
            snapshot(msrpClearedProduct, brandToken, PricingDownrankSignal.EGREGIOUS_MSRP, 99L, T1),
            snapshot(msrpClearedProduct, brandToken, SECONDARY_SIGNAL, 45L, T1),
            snapshot(bothClearedProduct, brandToken, PricingDownrankSignal.EGREGIOUS_MSRP, 99L, T1),
            snapshot(bothClearedProduct, brandToken, SECONDARY_SIGNAL, 60L, T1),
        )

        val plan = PricingDownrankSyncPlanner.plan(
            existingRows = existing,
            incomingBySignal = mapOf(
                PricingDownrankSignal.EGREGIOUS_MSRP to listOf(
                    PricingDownrankSignalCandidate(bothSignalsProduct, brandToken, 99L),
                ),
                SECONDARY_SIGNAL to listOf(
                    PricingDownrankSignalCandidate(bothSignalsProduct, brandToken, 55L),
                    PricingDownrankSignalCandidate(msrpClearedProduct, brandToken, 50L),
                ),
            ),
            now = T2,
        )

        with(plan) {
            assertThat(activeScoresByProductToken).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    bothSignalsProduct to 99L,
                    msrpClearedProduct to 50L,
                ),
            )
            assertThat(liftedProductTokens).containsExactly(bothClearedProduct)
            assertThat(activeProductCountBySignal).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    PricingDownrankSignal.EGREGIOUS_MSRP to 1,
                    SECONDARY_SIGNAL to 2,
                ),
            )
        }

        val secondaryUpdate = plan.upserts.single {
            it.productToken == msrpClearedProduct && it.signal == SECONDARY_SIGNAL
        }
        assertThat(secondaryUpdate.score).isEqualTo(50L)
        assertThat(secondaryUpdate.firstFlaggedAt).isEqualTo(T1)
    }

    @Test
    fun `preserves non-evaluated signals when syncing a single signal`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val existing = listOf(
            snapshot(productToken, brandToken, PricingDownrankSignal.EGREGIOUS_MSRP, 99L, T1),
            snapshot(productToken, brandToken, SECONDARY_SIGNAL, 60L, T1),
        )

        val plan = PricingDownrankSyncPlanner.plan(
            existingRows = existing,
            incomingBySignal = mapOf(
                PricingDownrankSignal.EGREGIOUS_MSRP to listOf(),
            ),
            now = T2,
        )

        with(plan) {
            assertThat(activeScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 60L))
            assertThat(liftedProductTokens).isEmpty()
            assertThat(drops).hasSize(1)
            assertThat(drops.single().signal).isEqualTo(PricingDownrankSignal.EGREGIOUS_MSRP)
            assertThat(activeProductCountBySignal).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    PricingDownrankSignal.EGREGIOUS_MSRP to 0,
                    SECONDARY_SIGNAL to 1,
                ),
            )
        }
    }

    @Test
    fun `rejects stored signals outside a nonempty brand scope`() {
        val signal = PricingDownrankSignal.EGREGIOUS_MSRP
        val row = snapshot(Token.generate<PRODUCT>(), Token.generate<BRAND>(), signal, 99L, T1)

        assertThatThrownBy {
            PricingDownrankSyncPlanner.plan(
                existingRows = listOf(row),
                incomingBySignal = mapOf(signal to listOf()),
                now = T2,
                brandTokens = setOf(Token.generate<BRAND>()),
            )
        }.isIllegalArgumentException("Existing downrank signals must be within the requested brand scope")
    }

    @Test
    fun `deduplicates duplicate product candidates within one signal by max score`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        val plan = PricingDownrankSyncPlanner.plan(
            existingRows = listOf(),
            incomingBySignal = mapOf(
                SECONDARY_SIGNAL to listOf(
                    PricingDownrankSignalCandidate(productToken, brandToken, 40L),
                    PricingDownrankSignalCandidate(productToken, brandToken, 75L),
                    PricingDownrankSignalCandidate(productToken, brandToken, 55L),
                ),
            ),
            now = T1,
        )

        assertThat(plan.activeScoresByProductToken).containsExactlyEntriesOf(mapOf(productToken to 75L))
        assertThat(plan.upserts).hasSize(1)
        assertThat(plan.upserts.single().score).isEqualTo(75L)
    }

    @Test
    fun `rejects conflicting brand tokens for the same product within a signal`() {
        val productToken = Token.generate<PRODUCT>()
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()

        assertThatThrownBy {
            PricingDownrankSyncPlanner.plan(
                existingRows = listOf(),
                incomingBySignal = mapOf(
                    SECONDARY_SIGNAL to listOf(
                        PricingDownrankSignalCandidate(productToken, brandA, 40L),
                        PricingDownrankSignalCandidate(productToken, brandB, 60L),
                    ),
                ),
                now = T1,
            )
        }.isIllegalArgumentException(
            "Conflicting brand tokens for product $productToken in signal ${SECONDARY_SIGNAL.id}: $brandA vs $brandB",
        )
    }

    @Test
    fun `empty brandTokens scope produces an empty no-op plan`() {
        val existing = listOf(
            snapshot(
                productToken = Token.generate<PRODUCT>(),
                brandToken = Token.generate<BRAND>(),
                signal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = 99L,
                firstFlaggedAt = T1,
            ),
        )

        val plan = PricingDownrankSyncPlanner.plan(
            existingRows = existing,
            incomingBySignal = mapOf(PricingDownrankSignal.EGREGIOUS_MSRP to listOf()),
            now = T2,
            brandTokens = setOf(),
        )

        with(plan) {
            assertThat(activeScoresByProductToken).isEmpty()
            assertThat(liftedProductTokens).isEmpty()
            assertThat(upserts).isEmpty()
            assertThat(drops).isEmpty()
            assertThat(hasDynamoWrites).isFalse()
        }
    }

    @Test
    fun `rejects candidates whose brand is outside the requested brandTokens scope`() {
        val scopedBrand = Token.generate<BRAND>()
        val otherBrand = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            PricingDownrankSyncPlanner.plan(
                existingRows = listOf(),
                incomingBySignal = mapOf(
                    PricingDownrankSignal.EGREGIOUS_MSRP to listOf(
                        PricingDownrankSignalCandidate(productToken, otherBrand, 99L),
                    ),
                ),
                now = T1,
                brandTokens = setOf(scopedBrand),
            )
        }.isIllegalArgumentException(
            "Candidate brand $otherBrand for product $productToken is outside requested scope",
        )
    }

    private fun snapshot(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        signal: PricingDownrankSignal,
        score: Long,
        firstFlaggedAt: DateTime,
        version: Long = 0L,
    ): ExistingDownrankSignalSnapshot = ExistingDownrankSignalSnapshot(
        id = Id.generate(),
        version = version,
        productToken = productToken,
        brandToken = brandToken,
        signal = signal,
        score = score,
        firstFlaggedAt = firstFlaggedAt,
    )
}
