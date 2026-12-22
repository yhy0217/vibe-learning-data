package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val MAX_RESULTS = 100
private const val BRAND_IN_CHUNK_SIZE = 500
private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownQueriesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Test
    fun `findBrandTokensWithNextExpirationAtOrBefore returns brands expiring at or before now`() {
        val expiredBrandToken = createCooldown(nextExpirationAt = NOW.minusDays(1))
        val expiringNowBrandToken = createCooldown(nextExpirationAt = NOW)
        createCooldown(nextExpirationAt = NOW.plusDays(1))
        createCooldown(nextExpirationAt = null)

        val brandTokens = findBrandTokens(maxResults = MAX_RESULTS)

        assertThat(brandTokens).containsExactly(expiredBrandToken, expiringNowBrandToken)
    }

    @Test
    fun `findBrandTokensWithNextExpirationAtOrBefore caps results at the earliest expirations`() {
        val earliestBrandToken = createCooldown(nextExpirationAt = NOW.minusDays(3))
        val secondBrandToken = createCooldown(nextExpirationAt = NOW.minusDays(2))
        createCooldown(nextExpirationAt = NOW.minusDays(1))

        val brandTokens = findBrandTokens(maxResults = 2)

        assertThat(brandTokens).containsExactly(earliestBrandToken, secondBrandToken)
    }

    @Test
    fun `findBrandTokensWithNextExpirationAtOrBefore returns nothing when maxResults is not positive`() {
        createCooldown(nextExpirationAt = NOW.minusDays(1))

        assertThat(findBrandTokens(maxResults = 0)).isEmpty()
    }

    @Test
    fun `findByBrandTokens returns only the requested brands that have a row`() {
        val firstBrandToken = createCooldown(nextExpirationAt = NOW.plusDays(1))
        val secondBrandToken = createCooldown(nextExpirationAt = NOW.minusDays(1))
        createCooldown(nextExpirationAt = NOW.plusDays(1))

        val cooldowns = transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.findByBrandTokens(
                session = session,
                brandTokens = setOf(firstBrandToken, secondBrandToken, Token.generate()),
            )
        }

        assertThat(cooldowns.map { it.brandToken }).containsExactlyInAnyOrder(firstBrandToken, secondBrandToken)
    }

    @Test
    fun `findByBrandTokens returns rows from every chunk when the input exceeds the chunk size`() {
        val requestedBrandTokens = List(BRAND_IN_CHUNK_SIZE + 50) { Token.generate<BRAND>() }
        val seededBrandTokens = listOf(0, BRAND_IN_CHUNK_SIZE - 1, BRAND_IN_CHUNK_SIZE, requestedBrandTokens.lastIndex)
            .map { requestedBrandTokens[it] }
        for (brandToken in seededBrandTokens) {
            createCooldown(nextExpirationAt = NOW.plusDays(1), brandToken = brandToken)
        }

        val cooldowns = transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.findByBrandTokens(
                session = session,
                brandTokens = requestedBrandTokens.toSet(),
            )
        }

        assertThat(cooldowns.map { it.brandToken }).containsExactlyInAnyOrderElementsOf(seededBrandTokens)
    }

    @Test
    fun `findByBrandTokens returns nothing for empty input`() {
        createCooldown(nextExpirationAt = NOW.plusDays(1))

        val cooldowns = transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.findByBrandTokens(session = session, brandTokens = setOf())
        }

        assertThat(cooldowns).isEmpty()
    }

    private fun findBrandTokens(maxResults: Int): List<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.findBrandTokensWithNextExpirationAtOrBefore(
                session = session,
                now = NOW,
                maxResults = maxResults,
            )
        }
    }

    private fun createCooldown(
        nextExpirationAt: DateTime?,
        brandToken: Token<BRAND> = Token.generate(),
    ): Token<BRAND> {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
                cooldownExpirations = nextExpirationAt?.let {
                    mapOf(
                        WSP_ENFORCEMENT to it,
                        MSRP_ENFORCEMENT to it.plusDays(30),
                    )
                } ?: mapOf(),
            )
        }
        return brandToken
    }
}
