package com.faire.catalogs.pricing_parity.cooldown

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.cooldown.task.PruneExpiredBrandPricingIssueCooldownsTask
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val PAST = DateTime.parse("2026-09-01T00:00:00.000Z")
private val FUTURE = DateTime.parse("2026-10-01T00:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PruneExpiredBrandPricingIssueCooldownsTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: PruneExpiredBrandPricingIssueCooldownsTask

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        settingsMutator.writeSingleValue(BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED, true)
    }

    @Test
    fun `prunes expired programs and keeps unexpired programs`() {
        val brandToken = seedCooldown(
            mapOf(
                WSP_ENFORCEMENT to PAST,
                MSRP_ENFORCEMENT to FUTURE,
            ),
        )

        task.doWork()

        assertCooldownRow(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to FUTURE),
            nextExpirationAt = FUTURE,
        )
    }

    @Test
    fun `leaves brands whose cooldowns have not expired untouched`() {
        val brandToken = seedCooldown(mapOf(MSRP_ENFORCEMENT to FUTURE))

        task.doWork()

        assertCooldownRow(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to FUTURE),
            nextExpirationAt = FUTURE,
        )
    }

    @Test
    fun `deletes the row when no cooldown state is left`() {
        val brandToken = seedCooldown(
            mapOf(
                WSP_ENFORCEMENT to PAST,
                MSRP_ENFORCEMENT to PAST,
            ),
        )

        task.doWork()

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `does nothing when pruning is disabled`() {
        settingsMutator.writeSingleValue(BRAND_PRICING_ISSUE_COOLDOWN_PRUNING_ENABLED, false)
        val brandToken = seedCooldown(mapOf(WSP_ENFORCEMENT to PAST))

        task.doWork()

        assertCooldownRow(
            brandToken = brandToken,
            expirations = mapOf(WSP_ENFORCEMENT to PAST),
            nextExpirationAt = PAST,
        )
    }

    private fun seedCooldown(expirations: Map<PricingProgram, DateTime>): Token<BRAND> {
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = expirations.keys,
                cooldownExpirations = expirations,
            )
        }
        return brandToken
    }

    private fun assertCooldownRow(
        brandToken: Token<BRAND>,
        expirations: Map<PricingProgram, DateTime>,
        nextExpirationAt: DateTime,
    ) {
        transactor.callPrimaryReadOnly { session ->
            with(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)!!) {
                assertThat(cooldownPrograms).containsExactlyInAnyOrderElementsOf(expirations.keys)
                assertThat(cooldownExpirations).isEqualTo(expirations)
                assertThat(this.nextExpirationAt).isEqualTo(nextExpirationAt)
            }
        }
    }
}
