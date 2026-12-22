package com.faire.catalogs.persistence.pricing_parity

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.queries.PricingDownrankProductSignalQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val FIRST_FLAGGED_AT = DateTime.parse("2026-12-10T16:00:00.123Z")
private val SECONDARY_SIGNAL = PricingDownrankSignal("LOW_MARGIN")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbPricingDownrankProductSignalTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var signalFactory: DbPricingDownrankProductSignal.Factory

    @Test
    fun `create round-trips per-signal state and supports brand, product, and signal queries`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            signalFactory.create(
                session = session,
                productToken = productA,
                brandToken = brandA,
                downrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
                firstFlaggedAt = FIRST_FLAGGED_AT,
            )
            signalFactory.create(
                session = session,
                productToken = productA,
                brandToken = brandA,
                downrankSignal = SECONDARY_SIGNAL,
                score = 55L,
                firstFlaggedAt = FIRST_FLAGGED_AT,
            )
            signalFactory.create(
                session = session,
                productToken = productB,
                brandToken = brandB,
                downrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
                firstFlaggedAt = FIRST_FLAGGED_AT,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val byProductA = PricingDownrankProductSignalQueries.findByProductToken(session, productA)
            assertThat(byProductA).hasSize(2)
            assertThat(byProductA.map { it.downrankSignal }).containsExactlyInAnyOrder(
                PricingDownrankSignal.EGREGIOUS_MSRP,
                SECONDARY_SIGNAL,
            )
            val dbMsrp = byProductA.single { it.downrankSignal == PricingDownrankSignal.EGREGIOUS_MSRP }
            with(dbMsrp) {
                assertThat(productToken).isEqualTo(productA)
                assertThat(brandToken).isEqualTo(brandA)
                assertThat(score).isEqualTo(99L)
                assertThat(firstFlaggedAt).isEqualTo(FIRST_FLAGGED_AT)
                assertThat(isCreatedAtInitialized()).isTrue()
                assertThat(isUpdatedAtInitialized()).isTrue()
            }

            assertThat(PricingDownrankProductSignalQueries.findByBrandTokens(session, setOf(brandB)))
                .extracting("productToken")
                .containsExactly(productB)

            assertThat(PricingDownrankProductSignalQueries.findBySignal(session, SECONDARY_SIGNAL))
                .extracting("productToken")
                .containsExactly(productA)

            assertThat(PricingDownrankProductSignalQueries.findAll(session)).hasSize(3)
        }
    }

    @Test
    fun `updateScoreAndBrand preserves firstFlaggedAt and skips no-op updates`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        val initialVersion = transactor.callPrimary { session ->
            signalFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandA,
                downrankSignal = SECONDARY_SIGNAL,
                score = 40L,
                firstFlaggedAt = FIRST_FLAGGED_AT,
            ).version
        }

        val noOpChanged = transactor.callPrimary { session ->
            val dbRow = PricingDownrankProductSignalQueries.findByProductToken(session, productToken).single()
            dbRow.updateScoreAndBrand(score = 40L, brandToken = brandA)
        }
        assertThat(noOpChanged).isFalse()

        val updated = transactor.callPrimary { session ->
            val dbRow = PricingDownrankProductSignalQueries.findByProductToken(session, productToken).single()
            val changed = dbRow.updateScoreAndBrand(score = 70L, brandToken = brandB)
            session.update(dbRow)
            changed
        }
        assertThat(updated).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbReloaded = PricingDownrankProductSignalQueries.findByProductToken(session, productToken).single()
            with(dbReloaded) {
                assertThat(score).isEqualTo(70L)
                assertThat(brandToken).isEqualTo(brandB)
                assertThat(firstFlaggedAt).isEqualTo(FIRST_FLAGGED_AT)
                assertThat(version).isGreaterThan(initialVersion)
            }
        }
    }

    @Test
    fun `inserting a second row for the same product and signal is rejected`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            signalFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                downrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP,
                score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
                firstFlaggedAt = FIRST_FLAGGED_AT,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                signalFactory.create(
                    session = session,
                    productToken = productToken,
                    brandToken = brandToken,
                    downrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP,
                    score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
                    firstFlaggedAt = FIRST_FLAGGED_AT,
                )
            }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }
}
