package com.faire.product

import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.AUT_10_VAT
import com.faire.common.ReducedTaxRate.IRL_4_8_VAT
import com.faire.core.event.PublishableEntityModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.tax.ProductTaxProfileEvent
import com.faire.proto.data.CanadaFullyReduced
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.SubNationalTaxOverride
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class ProductTaxProfileEventEmissionTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbProductTaxProfile::class,
            DbProductTaxProfileEntry::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            RealEventPublisherModule(),
            PublishableEntityModule<DbProductTaxProfile>(),
            ProductTaxProfileEventPublisherModule,
        )
        .buildMiskTestModule(ProductTaxProfileEventEmissionTest::class)

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create tax profile with single reduced rate emits event`() {
        val reducedRates = listOf(AUT_10_VAT)
        val expectedHash = ReducedTaxRate.hashReducedTaxRates(reducedRates)

        transactor.callPrimary { session ->
            DbProductTaxProfile.create(session, reducedRates)
        }

        with(eventBus.listPublishedEvents<ProductTaxProfileEvent>().single()) {
            assertThat(HashCode.fromString(reducedRatesSha256Hash).asBytes()).isEqualTo(expectedHash)
            assertThat(this.reducedRates).containsExactly(AUT_10_VAT.name)
            assertThat(countryTaxTreatment).isNull()
        }
    }

    @Test
    fun `create tax profile with country tax treatment emits and stores it`() {
        val reducedRates = listOf(AUT_10_VAT)
        val britishColumbiaExempt = ProductCountryTaxTreatment(
            canada = CanadaTaxTreatment(
                subNationalOverrides = CanadaSubNationalOverrides(
                    overrides = mapOf("BC" to SubNationalTaxOverride(type = SubNationalTaxOverride.OverrideType.EXEMPT)),
                ),
            ),
        )

        transactor.callPrimary { session ->
            DbProductTaxProfile.create(
                session = session,
                reducedRates = reducedRates,
                countryTaxTreatment = britishColumbiaExempt,
            )
        }

        assertThat(eventBus.listPublishedEvents<ProductTaxProfileEvent>().single().countryTaxTreatment)
            .isEqualTo(britishColumbiaExempt)
        val storedTreatment = transactor.callPrimaryReadOnly { session ->
            ProductTaxProfileQueries.singleOrNullByReducedRatesHash(
                session = session,
                reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(reducedRates, britishColumbiaExempt),
            )?.countryTaxTreatment
        }
        assertThat(storedTreatment).isEqualTo(britishColumbiaExempt)
    }

    @Test
    fun `create tax profile with fully reduced treatment stores it`() {
        val reducedRates = listOf(IRL_4_8_VAT)
        val fullyReduced = ProductCountryTaxTreatment(
            canada = CanadaTaxTreatment(fullyReduced = CanadaFullyReduced()),
        )

        transactor.callPrimary { session ->
            DbProductTaxProfile.create(
                session = session,
                reducedRates = reducedRates,
                countryTaxTreatment = fullyReduced,
            )
        }

        val storedTreatment = transactor.callPrimaryReadOnly { session ->
            ProductTaxProfileQueries.singleOrNullByReducedRatesHash(
                session = session,
                reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(reducedRates, fullyReduced),
            )?.countryTaxTreatment
        }
        assertThat(storedTreatment).isEqualTo(fullyReduced)
    }

    @Test
    fun `create tax profile with multiple reduced rates emits event`() {
        val reducedRates = listOf(AUT_10_VAT, IRL_4_8_VAT)
        val expectedHash = ReducedTaxRate.hashReducedTaxRates(reducedRates)

        transactor.callPrimary { session ->
            DbProductTaxProfile.create(session, reducedRates)
        }

        with(eventBus.listPublishedEvents<ProductTaxProfileEvent>().single()) {
            assertThat(HashCode.fromString(reducedRatesSha256Hash).asBytes()).isEqualTo(expectedHash)
            assertThat(this.reducedRates).containsExactlyInAnyOrder(AUT_10_VAT.name, IRL_4_8_VAT.name)
        }
    }

    @Test
    fun `create tax profile with reversed order produces same hash`() {
        val rates = listOf(AUT_10_VAT, IRL_4_8_VAT)
        val reversedRates = rates.reversed()
        val expectedHash = ReducedTaxRate.hashReducedTaxRates(rates)

        val dbProductTaxProfile = transactor.callPrimary { session ->
            DbProductTaxProfile.create(session, reversedRates)
        }
        assertThat(dbProductTaxProfile.reduceRatesSha256Hash).isEqualTo(expectedHash)

        with(eventBus.listPublishedEvents<ProductTaxProfileEvent>().single()) {
            assertThat(HashCode.fromString(reducedRatesSha256Hash).asBytes()).isEqualTo(expectedHash)
        }
    }
}
