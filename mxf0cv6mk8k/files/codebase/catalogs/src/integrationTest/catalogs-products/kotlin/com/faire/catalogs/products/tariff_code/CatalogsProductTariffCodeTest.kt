package com.faire.catalogs.products.tariff_code

import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProductOption
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.orders.international.upsertKnownTariffCode
import com.faire.product.ProductBuilder
import com.faire.product.blueOption
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.redOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TARIFF_CODE = "444444"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TARIFF_CODES)
internal class CatalogsProductTariffCodeTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    fun `can set tariff code on a product option`() {
        val product = productBuilderProvider.get().build(brand)
        val updatedProduct = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    ProductOption(
                        token = product.options.single().token,
                        tariffCode = "6103.22.0050",
                        wholesalePriceCents = product.options.single()
                            .findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents,
                        retailPriceCents = product.options.single()
                            .findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents,
                    ),
                ),
            ),
        ).product!!
        assertThat(updatedProduct.options.single().tariffCode).isEqualTo("610322")

        assertThatThrownBy {
            brandUser.updateProduct(
                updatedProduct.copy(
                    options = listOf(
                        ProductOption(
                            token = product.options.single().token,
                            tariffCode = "1234",
                            wholesalePriceCents = product.options.single()
                                .findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents,
                            retailPriceCents = product.options.single()
                                .findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents,
                        ),
                    ),
                ),
            )
        }.isServiceException(ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID)
            .hasLocalizedMessageContaining("Please enter a valid HS6 Tariff Code.")
    }

    @Test
    fun `update deleted product option tariff code`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "red")
            .addProductOptionVariant("Color", "blue")
            .build(brand)

        assertThat(brandUser.deleteProductOption(product.token!!, product.redOption().token!!)).isTrue()

        val redOptionUpdate = product.redOption().copy(
            brandCode = "4567",
            tariffCode = "123123",
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        val productUpdate = product.copy(options = listOf(redOptionUpdate, product.blueOption()))
        val updatedProduct = brandUser.updateProduct(productUpdate).product!!
        assertThat(updatedProduct.options.single().token).isEqualTo(product.blueOption().token)

        with(brandUser.allProducts.single().options.single { it.token == product.redOption().token }) {
            assertThat(name).isEqualTo("red")
            assertThat(brandCode).isEqualTo("4567")
            assertThat(tariffCode).isEqualTo("123123")
        }
    }

    @Test
    fun `can delete a product option whose tariff code was flagged invalid after it was saved`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "red") { tariffCode(TARIFF_CODE) }
            .addProductOptionVariant("Color", "blue")
            .build(brand)
        serviceEventFixture.upsertKnownTariffCode(TARIFF_CODE, valid = false)

        brandUser.deleteProductOption(product.token!!, product.redOption().token!!)

        with(brandUser.allProducts.single().options.single { it.token == product.redOption().token }) {
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            assertThat(tariffCode).isEqualTo(TARIFF_CODE)
        }
    }
}
