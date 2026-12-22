package com.faire.catalogs.products.lead_time

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeConfigLoader
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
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

private object ProductLeadTimeConfigLoaderTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeConfigLoaderTest {
    @MiskTestModule
    private val module = ProductLeadTimeConfigLoaderTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

    @Inject
    private lateinit var productLeadTimeConfigLoader: ProductLeadTimeConfigLoader

    @Test
    fun `returns empty map when no product tokens provided`() {
        val configs = productLeadTimeConfigLoader.loadLeadTimeConfigs(
            productTokens = listOf(),
            brandTokenForOwnershipFilter = null,
        )

        assertThat(configs).isEmpty()
    }

    @Test
    fun `returns empty map when no products have overrides`() {
        val brand = brandBuilderProvider.get().build()
        val product = buildProductWithActiveCustomization(brand)

        val configs = productLeadTimeConfigLoader.loadLeadTimeConfigs(
            productTokens = listOf(product.token!!.toToken<PRODUCT>()),
            brandTokenForOwnershipFilter = null,
        )

        assertThat(configs).isEmpty()
    }

    @Test
    fun `excludes soft-deleted lead time rows`() {
        val brand = brandBuilderProvider.get().build()
        val product1 = buildProductWithActiveCustomization(brand)
        val product2 = buildProductWithActiveCustomization(brand)
        val product1Token = product1.token!!.toToken<PRODUCT>()
        val product2Token = product2.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbLeadTime1 = productLeadTimeFactory.create(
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
            dbLeadTime1.delete()
            session.update(dbLeadTime1)
        }

        val configs = productLeadTimeConfigLoader.loadLeadTimeConfigs(
            productTokens = listOf(product1Token, product2Token),
            brandTokenForOwnershipFilter = null,
        )

        assertThat(configs).doesNotContainKey(product1Token.id)
        assertThat(configs).containsKey(product2Token.id)
    }

    @Test
    fun `excludes soft-deleted products when no ownership filter is applied`() {
        val brand = brandBuilderProvider.get().build()
        val product = buildProductWithActiveCustomization(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            dbProduct.delete()
            session.update(dbProduct)
        }

        val configs = productLeadTimeConfigLoader.loadLeadTimeConfigs(
            productTokens = listOf(productToken),
            brandTokenForOwnershipFilter = null,
        )

        assertThat(configs).doesNotContainKey(productToken.id)
    }

    @Test
    fun `returns configs across brands when no ownership filter is applied`() {
        val brand1 = brandBuilderProvider.get().build()
        val brand2 = brandBuilderProvider.get().build()
        val product1 = buildProductWithActiveCustomization(brand1)
        val product2 = buildProductWithActiveCustomization(brand2)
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

        val configs = productLeadTimeConfigLoader.loadLeadTimeConfigs(
            productTokens = listOf(product1Token, product2Token),
            brandTokenForOwnershipFilter = null,
        )

        assertThat(configs).containsKey(product1Token.id)
        assertThat(configs).containsKey(product2Token.id)
    }

    private fun buildProductWithActiveCustomization(brand: BrandEvent): Product {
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
            .build(brand)
    }
}
