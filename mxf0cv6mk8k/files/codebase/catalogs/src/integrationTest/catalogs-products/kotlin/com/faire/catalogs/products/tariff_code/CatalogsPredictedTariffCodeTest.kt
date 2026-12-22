package com.faire.catalogs.products.tariff_code

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.international.upsertKnownTariffCode
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.task.TestTariffCodePredictor
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INVALID_CODE = "555666"
private const val UNKNOWN_CODE = "666777"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TARIFF_CODES)
internal class CatalogsPredictedTariffCodeTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var tariffCodePredictor: TestTariffCodePredictor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @RunJobs
    @Test
    fun `Only valid tariffs are set by predictions`() {
        val usaBrand = brandBuilderProvider.get().setShipsFrom(Country.USA).build()

        val validTariffProduct = productBuilderProvider.get().build(usaBrand)
        val validTariffProductOption = validTariffProduct.options.single()

        val fraBrand1 = brandBuilderProvider.get().setShipsFrom(Country.FRA).build()
        val invalidTariffProduct = productBuilderProvider.get().build(fraBrand1)
        val invalidTariffProductOption = invalidTariffProduct.options.single()

        val fraBrand2 = brandBuilderProvider.get().setShipsFrom(Country.FRA).build()
        val unknownTariffProduct = productBuilderProvider.get().build(fraBrand2)
        val unknownTariffProductOption = unknownTariffProduct.options.single()

        serviceEventFixture.upsertKnownTariffCode(INVALID_CODE, false)
        serviceEventFixture.upsertKnownTariffCode("000001", true)

        tariffCodePredictor.setPredictions(
            mapOf(
                validTariffProduct.token!!.toToken<PRODUCT>() to "000001",
                invalidTariffProduct.token!!.toToken<PRODUCT>() to INVALID_CODE,
                unknownTariffProduct.token!!.toToken<PRODUCT>() to UNKNOWN_CODE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val validTariffOption = ProductOptionQueries.findByToken(session, validTariffProductOption.token!!)
            assertThat(validTariffOption.predictedTariffCode).isEqualTo("000001")

            val invalidTariffOption = ProductOptionQueries.findByToken(session, invalidTariffProductOption.token!!)
            assertThat(invalidTariffOption.predictedTariffCode).isNull()

            val unknownTariffOption = ProductOptionQueries.findByToken(session, unknownTariffProductOption.token!!)
            assertThat(unknownTariffOption.predictedTariffCode).isEqualTo(UNKNOWN_CODE)
        }
    }

    @RunJobs
    @Test
    fun `Multiple tariff batches`() {
        val brand = brandBuilderProvider.get().setShipsFrom(Country.GBR).build()
        val productOptions = (1..11).map {
            val product = productBuilderProvider.get().build(brand)
            product.options.single()
        }

        tariffCodePredictor.setPredictions(
            productOptions.associate { it.productToken!!.toToken<PRODUCT>() to "000001" },
        )

        transactor.callPrimaryReadOnly { session ->
            for (option in productOptions) {
                val validTariffOption = ProductOptionQueries.findByToken(session, option.token!!)
                assertThat(validTariffOption.predictedTariffCode).isEqualTo("000001")
            }
        }
    }
}
