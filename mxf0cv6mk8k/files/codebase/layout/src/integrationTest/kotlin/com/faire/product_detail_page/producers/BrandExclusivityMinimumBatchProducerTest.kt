package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val EXCLUSIVITY_MINIMUM_AMOUNT_MINOR = 2000_00L

// DEFAULT_FAKE_RATES: USD -> EUR = 0.8
private const val EXCLUSIVITY_MINIMUM_AMOUNT_MINOR_IN_EUR = 1600_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandExclusivityMinimumBatchProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandExclusivityMinimumBatchProducer: BrandExclusivityMinimumBatchProducer

    @Test
    fun `produces returns an empty map when shouldSkipExclusivityComputation is true`() {
        val brand = testSetupHelper.createBrand()

        val result = brandExclusivityMinimumBatchProducer.produces(
            listOf(brand.token),
            true,
            USD,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces returns an empty map when the currency unit is null`() {
        val brand = testSetupHelper.createBrand()

        val result = brandExclusivityMinimumBatchProducer.produces(
            listOf(brand.token),
            false,
            null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `brand with brandExclusivityEnabled false resolves to not enabled`() {
        val brand = testSetupHelper.createBrand()
        publishExclusivityMinimum(brandToken = brand.token, brandExclusivityEnabled = false)

        val result = brandExclusivityMinimumBatchProducer.produces(
            listOf(brand.token),
            false,
            USD,
        )

        assertThat(result).containsKey(brand.token)
        assertThat(result.getValue(brand.token).brandExclusivityEnabled).isFalse()
    }

    @Test
    fun `brand with no replicated row is absent from the map and the AVAILABLE predicate reads it as exclusivity enabled`() {
        // Deliberate fail-open path inherited from the monolith: a brand with no replicated row must be
        // absent here, because the downstream AVAILABLE predicate treats an absent entry as enabled.
        val brandWithoutReplication = testSetupHelper.createBrand()

        val result = brandExclusivityMinimumBatchProducer.produces(
            listOf(brandWithoutReplication.token),
            false,
            USD,
        )

        assertThat(result).doesNotContainKey(brandWithoutReplication.token)
        assertThat(result[brandWithoutReplication.token]?.brandExclusivityEnabled != false).isTrue()
    }

    @Test
    fun `converts the minimum into the requested currency`() {
        val brand = testSetupHelper.createBrand()
        publishExclusivityMinimum(
            brandToken = brand.token,
            amountMinor = EXCLUSIVITY_MINIMUM_AMOUNT_MINOR,
            currency = USD.code,
            brandExclusivityEnabled = true,
        )

        val result = brandExclusivityMinimumBatchProducer.produces(
            listOf(brand.token),
            false,
            EUR,
        )

        with(result.getValue(brand.token).minimum!!) {
            assertThat(amountCents).isEqualTo(EXCLUSIVITY_MINIMUM_AMOUNT_MINOR_IN_EUR)
            assertThat(currency).isEqualTo(EUR.code)
        }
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
