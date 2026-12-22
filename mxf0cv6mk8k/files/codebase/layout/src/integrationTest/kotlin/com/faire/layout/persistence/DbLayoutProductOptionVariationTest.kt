package com.faire.layout.persistence

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbLayoutProductOptionVariationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `create DbLayoutProductOptionVariation`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val option = testSetupHelper.createProductOption(product.token, brand.token)

        transactor.callPrimary { session ->
            val entry1 = ProductVariationMapEvent.Entry(
                name = "color",
                type = ProductVariationType.COLOR,
                values = listOf(),
            )
            val dbProductVariationMapEntry = DbLayoutProductVariationMapEntry(
                productToken = product.token,
                entry = entry1,
            )
            session.save(dbProductVariationMapEntry)

            val dbOption = ProductsQueries.findByToken(session, product.token).publishedOptions
                .single { it.token == option.token }
            val dbLayoutProductOptionVariation = DbLayoutProductOptionVariation(
                productOption = dbOption,
                name = "color",
                value = "red",
                dbLayoutProductVariationMapEntry = dbProductVariationMapEntry,
            )

            session.save(dbLayoutProductOptionVariation)
        }

        transactor.callPrimary { session ->
            val dbLayoutProductOptionVariation = session.withoutIndexChecking {
                createYawnCriteria(DbLayoutProductOptionVariationTable).uniqueResult()!!
            }

            with(dbLayoutProductOptionVariation) {
                assertThat(this.cid.productOptionToken).isEqualTo(option.token)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.cid.name).isEqualTo("color")
                assertThat(this.value).isEqualTo("red")
            }
        }
    }
}
