package com.faire.catalogs.persistence.pricing_parity

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldownTable
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val CLOSED_CYCLE_PROGRAMS = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT)
private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val PAST = DateTime.parse("2026-09-01T00:00:00.000Z")
private val WSP_EXPIRES_AT = DateTime.parse("2026-09-15T12:00:00.000Z")
private val MSRP_EXPIRES_AT = DateTime.parse("2026-10-01T00:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbBrandPricingIssueCooldownTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Test
    fun `create round-trips JSON columns keyed by brand_token`() {
        val cooldownBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = cooldownBrandToken,
                cooldownPrograms = CLOSED_CYCLE_PROGRAMS,
                cooldownExpirations = mapOf(
                    WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                    MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                ),
                cooldownTypes = mapOf(WSP_ENFORCEMENT to CooldownType.MANUAL),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbLoaded = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, cooldownBrandToken)!!
            with(dbLoaded) {
                assertThat(brandToken).isEqualTo(cooldownBrandToken)
                assertThat(cooldownPrograms).isEqualTo(CLOSED_CYCLE_PROGRAMS)
                assertThat(cooldownExpirations).isEqualTo(
                    mapOf(
                        WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                        MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                    ),
                )
                assertThat(cooldownTypes).isEqualTo(mapOf(WSP_ENFORCEMENT to CooldownType.MANUAL))
                assertThat(nextExpirationAt).isEqualTo(WSP_EXPIRES_AT)
                assertThat(isCreatedAtInitialized()).isTrue()
                assertThat(isUpdatedAtInitialized()).isTrue()
            }
        }
    }

    @Test
    fun `nextExpirationAt is queryable and the secondary index exists`() {
        val cooldownBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = cooldownBrandToken,
                cooldownPrograms = CLOSED_CYCLE_PROGRAMS,
                cooldownExpirations = mapOf(
                    WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                    MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val matching = session.createYawnCriteria(DbBrandPricingIssueCooldownTable) { cooldowns ->
                addEq(cooldowns.brandToken, cooldownBrandToken)
                addLe(cooldowns.nextExpirationAt, WSP_EXPIRES_AT)
            }.list()
            assertThat(matching).hasSize(1)
            assertThat(matching.single().nextExpirationAt).isEqualTo(WSP_EXPIRES_AT)

            val indexNames = session.hibernateSession()
                .createNativeQuery(
                    "SELECT indexname FROM pg_indexes WHERE tablename = 'brand_pricing_issue_cooldowns'",
                )
                .list()
                .map { it.toString() }
            assertThat(indexNames).anyMatch { it.contains("next_expiration_at") }
        }
    }

    @Test
    fun `pruneExpiredCooldowns persists open-cycle programs and clears nextExpirationAt`() {
        val cooldownBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            val dbCooldown = cooldownFactory.create(
                session = session,
                brandToken = cooldownBrandToken,
                cooldownPrograms = CLOSED_CYCLE_PROGRAMS,
                cooldownExpirations = mapOf(WSP_ENFORCEMENT to PAST),
                cooldownTypes = mapOf(WSP_ENFORCEMENT to CooldownType.CLOSED_CYCLE),
            )
            dbCooldown.pruneExpiredCooldowns(NOW)
            session.update(dbCooldown)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbLoaded = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, cooldownBrandToken)!!
            with(dbLoaded) {
                assertThat(cooldownPrograms).containsExactly(MSRP_ENFORCEMENT)
                assertThat(cooldownExpirations).isEmpty()
                assertThat(cooldownTypes).isEmpty()
                assertThat(nextExpirationAt).isNull()
                assertThat(hasNoCooldownState()).isFalse()
            }
        }
    }

    @Test
    fun `inserting a second row for the same brand_token is rejected`() {
        val cooldownBrandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(session = session, brandToken = cooldownBrandToken)
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                cooldownFactory.create(session = session, brandToken = cooldownBrandToken)
            }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }
}
