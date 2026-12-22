package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.ExclusivityMinimum
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val EXCLUSIVITY_MINIMUM_AMOUNT_MINOR = 2000_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandExclusivityMinimumQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `findBrandExclusivityMinimums returns rows for the requested brand tokens`() {
        val brandOne = testSetupHelper.createBrand()
        val brandTwo = testSetupHelper.createBrand()
        val unrequestedBrand = testSetupHelper.createBrand()

        publishExclusivityMinimum(brandToken = brandOne.token, brandExclusivityEnabled = true)
        publishExclusivityMinimum(brandToken = brandTwo.token, brandExclusivityEnabled = false)
        publishExclusivityMinimum(brandToken = unrequestedBrand.token, brandExclusivityEnabled = true)

        val results = transactor.callReplicaReadOnly { session ->
            BrandExclusivityMinimumQueries.findBrandExclusivityMinimums(
                session = session,
                brandTokens = setOf(brandOne.token, brandTwo.token),
            )
        }

        assertThat(results.map { it.brandToken }).containsExactlyInAnyOrder(brandOne.token, brandTwo.token)
        assertThat(results.first { it.brandToken == brandOne.token }.brandExclusivityEnabled).isTrue()
        assertThat(results.first { it.brandToken == brandTwo.token }.brandExclusivityEnabled).isFalse()
    }

    @Test
    fun `findBrandExclusivityMinimums returns nothing for a brand token with no replicated row`() {
        val brandWithoutReplication = testSetupHelper.createBrand()

        val results = transactor.callReplicaReadOnly { session ->
            BrandExclusivityMinimumQueries.findBrandExclusivityMinimums(
                session = session,
                brandTokens = setOf(brandWithoutReplication.token),
            )
        }

        assertThat(results).isEmpty()
    }

    @Test
    fun `toWire produces the same proto shape the monolith source entity computes`() {
        val brand = testSetupHelper.createBrand()

        publishExclusivityMinimum(
            brandToken = brand.token,
            amountMinor = EXCLUSIVITY_MINIMUM_AMOUNT_MINOR,
            currency = USD.code,
            brandExclusivityEnabled = true,
            globalExclusivityThresholdEnabled = true,
            exclusivityRequestsEnabled = false,
        )

        val wire = transactor.callReplicaReadOnly { session ->
            BrandExclusivityMinimumQueries.findBrandExclusivityMinimums(session, setOf(brand.token))
                .single()
                .toWire(wireAdapter)
        }

        assertThat(wire).isEqualTo(
            ExclusivityMinimum(
                brandToken = brand.token.id,
                minimum = moneyOf(EXCLUSIVITY_MINIMUM_AMOUNT_MINOR, USD),
                brandExclusivityEnabled = true,
                globalExclusivityThresholdEnabled = true,
                exclusivityRequestsEnabled = false,
            ),
        )
    }

    private fun publishExclusivityMinimum(
        brandToken: Token<BRAND>,
        amountMinor: Long? = null,
        currency: String? = null,
        brandExclusivityEnabled: Boolean,
        globalExclusivityThresholdEnabled: Boolean = brandExclusivityEnabled,
        exclusivityRequestsEnabled: Boolean = false,
    ) {
        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 1L,
                brandToken = brandToken,
                amountMinor = amountMinor,
                currency = currency,
                brandExclusivityEnabled = brandExclusivityEnabled,
                globalExclusivityThresholdEnabled = globalExclusivityThresholdEnabled,
                exclusivityRequestsEnabled = exclusivityRequestsEnabled,
                latestExclusivityOptInAt = null,
            ),
        )
    }
}
