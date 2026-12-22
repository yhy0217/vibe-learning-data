package com.faire.catalogs.taxes

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.international.clearInvalidTariffCode
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TARIFF_CODES)
internal class CatalogsClearInvalidTariffCodeEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `consume event and clear invalid tariff code`() {
        val brand = serviceEventFixture.createBrand()

        val product = productBuilderProvider.get().build(brand)
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.clearInvalidTariffCode(
            listOf(Pair(productOptionToken, "123456")),
        )

        transactor.callPrimary { session ->
            val dbProductOption = ProductOptionQueries.findByToken(
                session = session,
                token = productOptionToken,
            )

            assertThat(dbProductOption.tariffCode).isNull()
            assertThat(dbProductOption.predictedTariffCode).isNull()
        }
    }
}
