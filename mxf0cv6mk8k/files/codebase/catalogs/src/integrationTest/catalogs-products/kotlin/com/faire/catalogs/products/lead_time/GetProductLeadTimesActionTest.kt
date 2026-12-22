package com.faire.catalogs.products.lead_time

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.products.lead_time.endpoint.GetProductLeadTimesAction
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class GetProductLeadTimesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

    @Test
    fun `returns lead time configs for products with overrides`() {
        val brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val product1 = buildProductWithActiveCustomization(brandUser)
        val product2 = buildProductWithActiveCustomization(brandUser)
        val product3 = buildProductWithActiveCustomization(brandUser)

        val product1Token = product1.token!!.toToken<PRODUCT>()
        val product2Token = product2.token!!.toToken<PRODUCT>()
        val product3Token = product3.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = product1Token,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            productLeadTimeFactory.create(
                session = session,
                productToken = product2Token,
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = 10L,
            )
        }

        val response = brandUser.getProductLeadTimes(
            productTokens = listOf(product1Token.id, product2Token.id, product3Token.id),
        )

        assertThat(response.leadTimeConfigsByProductToken).hasSize(2)

        val config1 = response.leadTimeConfigsByProductToken.getValue(product1Token.id)
        assertThat(config1.lowerBoundLeadTimeDays).isEqualTo(3L)
        assertThat(config1.upperBoundLeadTimeDays).isEqualTo(7L)

        val config2 = response.leadTimeConfigsByProductToken.getValue(product2Token.id)
        assertThat(config2.lowerBoundLeadTimeDays).isEqualTo(5L)
        assertThat(config2.upperBoundLeadTimeDays).isEqualTo(10L)

        assertThat(response.leadTimeConfigsByProductToken).doesNotContainKey(product3Token.id)
    }

    @Test
    fun `maker cannot access other brand's product lead times`() {
        val brandUser1 = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val brandUser2 = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())

        val product1 = buildProductWithActiveCustomization(brandUser1)
        val product2 = buildProductWithActiveCustomization(brandUser2)

        val product1Token = product1.token!!.toToken<PRODUCT>()
        val product2Token = product2.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = product1Token,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            productLeadTimeFactory.create(
                session = session,
                productToken = product2Token,
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = 10L,
            )
        }

        val response = brandUser1.getProductLeadTimes(
            productTokens = listOf(product1Token.id, product2Token.id),
        )

        assertThat(response.leadTimeConfigsByProductToken).hasSize(1)
        assertThat(response.leadTimeConfigsByProductToken).containsKey(product1Token.id)
        assertThat(response.leadTimeConfigsByProductToken).doesNotContainKey(product2Token.id)
    }

    private fun BrandUserTester.getProductLeadTimes(productTokens: List<String>) =
        action<GetProductLeadTimesAction>().getProductLeadTimes(
            request = GetProductLeadTimesRequest(
                productTokens = productTokens,
            ),
        )

    private fun buildProductWithActiveCustomization(brandUser: BrandUserTester): Product {
        val customization = ProductCustomization(
            fieldName = "Engraving",
            active = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        return productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brandUser.brand)
    }
}
