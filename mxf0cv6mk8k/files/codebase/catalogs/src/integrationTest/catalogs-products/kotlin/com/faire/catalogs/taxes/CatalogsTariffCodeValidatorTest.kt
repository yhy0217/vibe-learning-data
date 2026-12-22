package com.faire.catalogs.taxes

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.KnownTariffCodeQueries
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.international.upsertKnownTariffCode
import com.faire.persistence.Transactor
import com.faire.taxes.TariffCodeValidator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsTariffCodeValidatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var tariffCodeValidator: TariffCodeValidator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `tariff codes are validated`() {
        serviceEventFixture.upsertKnownTariffCode("444444", valid = true)
        serviceEventFixture.upsertKnownTariffCode("555555", valid = false)
        serviceEventFixture.upsertKnownTariffCode("666666", valid = false, validOverride = true)

        assertThat(tariffCodeValidator.validateAll(listOf("1234.56", "1234.5", "4444.44", "5555.55", "6666.66")))
            .containsExactlyEntriesOf(
                mapOf(
                    // Not in the db - assume it's fine.
                    "1234.56" to "123456",
                    // Not enough digits - no good.
                    "1234.5" to null,
                    // Known and good.
                    "4444.44" to "444444",
                    // Known and bad.
                    "5555.55" to null,
                    // Marked as invalid, but we override as valid.
                    "6666.66" to "666666",
                ),
            )
        assertThat(tariffCodeValidator.findInvalidCodes(listOf("1234.56", "1234.5", "4444.44", "5555.55", "6666.66")))
            .containsExactly("1234.5", "5555.55")
    }

    @Test
    fun `tariff code validation is updated`() {
        serviceEventFixture.upsertKnownTariffCode("555555", false)

        transactor.callPrimaryReadOnly { session ->
            val tariffCode = KnownTariffCodeQueries.findOrNull(session, "555555")
            assertThat(tariffCode!!.valid).isFalse()
        }

        serviceEventFixture.upsertKnownTariffCode("555555", true)

        transactor.callPrimaryReadOnly { session ->
            val tariffCode = KnownTariffCodeQueries.findOrNull(session, "555555")
            assertThat(tariffCode!!.valid).isTrue()
        }
    }

    @Test
    fun `tariff code validation override is updated`() {
        // Initially validOverride is false
        serviceEventFixture.upsertKnownTariffCode("555555", valid = false)

        transactor.callPrimaryReadOnly { session ->
            val tariffCode = KnownTariffCodeQueries.findOrNull(session, "555555")
            assertThat(tariffCode!!.valid).isFalse()
        }

        // Update validOverride to true
        serviceEventFixture.upsertKnownTariffCode("555555", valid = false, validOverride = true)

        transactor.callPrimaryReadOnly { session ->
            val tariffCode = KnownTariffCodeQueries.findOrNull(session, "555555")
            with(tariffCode!!) {
                assertThat(valid).isFalse()
                assertThat(validOverride).isTrue()
            }
        }

        // Update validOverride to false
        serviceEventFixture.upsertKnownTariffCode("555555", valid = false, validOverride = false)

        transactor.callPrimaryReadOnly { session ->
            val tariffCode = KnownTariffCodeQueries.findOrNull(session, "555555")
            with(tariffCode!!) {
                assertThat(valid).isFalse()
                assertThat(validOverride).isFalse()
            }
        }
    }
}
