package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandShippingPreferenceQueries
import com.faire.layout.persistence.DbBrandShippingPreferenceTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.BrandCountryInfo
import com.faire.retailers.free_duties.FreeDutiesReasonChecker
import com.faire.settings.SettingsMutator
import com.faire.shipments.BrandShippingPreferenceEvent
import com.faire.shipments.DdpSetting.ENABLE_DDP_DUTIES_SUPPRESSION
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutDdpBrandEligibilityCheckerTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var checker: DdpBrandEligibilityChecker
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var freeDutiesReasonChecker: FreeDutiesReasonChecker
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var transactor: Transactor

    private fun publishPreference(
        brandToken: Token<BRAND>,
        ddpWhitelisted: Boolean,
        version: Long = 0L,
    ): BrandShippingPreferenceEvent {
        val event = BrandShippingPreferenceEvent(
            brandToken = brandToken,
            version = version,
            ddpWhitelisted = ddpWhitelisted,
        )
        eventBus.simulatePublish(event)
        return event
    }

    private fun setDdpSuppressionEnabled(enabled: Boolean) {
        settingsMutator.writeConfiguration(ENABLE_DDP_DUTIES_SUPPRESSION) {
            segments {
                default { directValue = enabled }
            }
        }
    }

    @Test
    fun `syncs ddpWhitelisted from the event onto the replica`() {
        val brandToken = Token.generate<BRAND>()
        publishPreference(brandToken, ddpWhitelisted = true)

        transactor.callPrimaryReadOnly { session ->
            val preference = session.createYawnCriteria(DbBrandShippingPreferenceTable) { row ->
                addEq(row.brandToken, brandToken)
            }.uniqueResult()!!
            assertThat(preference.ddpWhitelisted).isTrue()
        }
    }

    @Test
    fun `a later event flips the replicated flag`() {
        val brandToken = Token.generate<BRAND>()
        publishPreference(brandToken, ddpWhitelisted = true, version = 0L)

        assertThat(checker.areBrandsWhitelistedForDdp(setOf(brandToken))).containsEntry(brandToken, true)

        publishPreference(brandToken, ddpWhitelisted = false, version = 1L)

        assertThat(checker.areBrandsWhitelistedForDdp(setOf(brandToken))).containsEntry(brandToken, false)
    }

    @Test
    fun `reports whitelist status per brand`() {
        val whitelisted = Token.generate<BRAND>()
        val notWhitelisted = Token.generate<BRAND>()
        publishPreference(whitelisted, ddpWhitelisted = true)
        publishPreference(notWhitelisted, ddpWhitelisted = false)

        assertThat(checker.areBrandsWhitelistedForDdp(setOf(whitelisted, notWhitelisted)))
            .containsExactlyInAnyOrderEntriesOf(mapOf(whitelisted to true, notWhitelisted to false))
    }

    @Test
    fun `reports false for a brand with no replicated preference`() {
        val brandToken = Token.generate<BRAND>()

        assertThat(checker.areBrandsWhitelistedForDdp(setOf(brandToken))).containsEntry(brandToken, false)
    }

    @Test
    fun `reports false for every brand when ddp suppression is disabled`() {
        val brandToken = Token.generate<BRAND>()
        publishPreference(brandToken, ddpWhitelisted = true)
        setDdpSuppressionEnabled(false)

        assertThat(checker.areBrandsWhitelistedForDdp(setOf(brandToken))).containsEntry(brandToken, false)
    }

    @Test
    fun `returns an empty map for no brands`() {
        assertThat(checker.areBrandsWhitelistedForDdp(setOf())).isEmpty()
    }

    /**
     * The interface takes an unbounded set — the monolith's cart and checkout callers pass every brand in an order —
     * so the lookup chunks its IN predicate. This spans more than one chunk to prove results are unioned across them
     * rather than truncated at the first.
     */
    @Test
    fun `resolves more brands than fit in a single query chunk`() {
        val whitelisted = (1..BrandShippingPreferenceQueries.CHUNK_SIZE + 1).map { Token.generate<BRAND>() }
        val notWhitelisted = Token.generate<BRAND>()
        for (brandToken in whitelisted) { publishPreference(brandToken, ddpWhitelisted = true) }
        publishPreference(notWhitelisted, ddpWhitelisted = false)

        val result = checker.areBrandsWhitelistedForDdp((whitelisted + notWhitelisted).toSet())

        assertThat(result.filterValues { it }.keys).containsExactlyInAnyOrderElementsOf(whitelisted)
        assertThat(result).containsEntry(notWhitelisted, false)
    }

    /**
     * FreeDutiesReasonChecker is the reason Layout needs this replica at all: it resolves DDP status itself when the
     * caller passes a null ddpWhitelisted, which is what the PDP path does. A whitelisted brand short-circuits to no
     * free-duties reason before any other setting is consulted, so this holds regardless of tax configuration.
     */
    @Test
    fun `free duties reason checker resolves ddp status through the replica`() {
        val brandToken = Token.generate<BRAND>()
        publishPreference(brandToken, ddpWhitelisted = true)

        val freeDutiesReason = freeDutiesReasonChecker.getFreeDutiesReasonByCountries(
            retailerToken = Token.generate(),
            sourceCountry = Country.CHN,
            destinationCountry = Country.FRA,
            applicableMembershipBenefits = null,
            brandCountryInfo = BrandCountryInfo(
                token = brandToken,
                basedInCountry = Country.CHN,
                shipsFromCountry = Country.CHN,
            ),
            itemsTotalAfterDiscount = null,
            ddpWhitelisted = null,
        )

        assertThat(freeDutiesReason).isNull()
    }
}
