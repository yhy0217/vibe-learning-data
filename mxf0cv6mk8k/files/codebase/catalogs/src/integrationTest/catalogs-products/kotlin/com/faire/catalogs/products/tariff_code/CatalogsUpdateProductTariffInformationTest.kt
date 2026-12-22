package com.faire.catalogs.products.tariff_code

import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isMultipleNotFound
import com.faire.api.isNotFound
import com.faire.api.isServiceException
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.tariff_code.service.ProductTariffInformationUpdaterServiceException.Type.HS6_TARIFF_CODE_UPDATE_EXCEPTION
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateTariffInformation
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.UpdateProductTariffInformationRequest.ProductTariffInformation
import com.faire.proto.data.UpdateProductTariffInformationRequest.ProductTariffInformation.ProductOptionTariffInformation
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.MassUnit.GRAMS
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.TARIFF_CODES)
internal class CatalogsUpdateProductTariffInformationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `can bulk provide tariff information`() {
        val product1 = brandUserTester.updateProduct(
            product = product.copy(
                options = product.options.map { productOption ->
                    productOption.copy(
                        measurements = Measurements(
                            height = 1.0,
                            width = 2.0,
                            length = 3.0,
                            distanceUnit = CENTIMETERS,
                            weight = 10.0,
                            massUnit = GRAMS,
                        ),
                    )
                },
            ).toBrandProductUpdate(),
        ).product!!
        val product2 = productBuilderProvider.get().build(brand)
        val product1TariffUpdate = ProductTariffInformation(
            madeInCountry = "Canada",
            tariffInformationByOptionToken = mapOf(
                product1.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "6103.22",
                    weightInPounds = 123.0,
                ),
            ),
        )
        val product2TariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                product2.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "6104.33",
                    weightInPounds = 123.0,
                ),
            ),
        )

        val products = brandUserTester.updateTariffInformation(
            tariffInformationByProductToken = mapOf(
                product1.token!! to product1TariffUpdate,
                product2.token!! to product2TariffUpdate,
            ),
            brandToken = brand.token,
        )

        val updatedProduct1 = products.single { it.token == product1.token }
        assertThat(updatedProduct1.madeInCountry).isEqualTo("CAN")
        with(updatedProduct1.options.single()) {
            assertThat(measurements!!.height).isEqualTo(1.0)
            assertThat(measurements!!.width).isEqualTo(2.0)
            assertThat(measurements!!.length).isEqualTo(3.0)
            assertThat(measurements!!.distanceUnit).isEqualTo(CENTIMETERS)
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(measurements!!.massUnit).isEqualTo(POUNDS)
            assertThat(tariffCode).isEqualTo("610322")
        }

        val updatedProduct2 = products.single { it.token == product2.token }
        assertThat(updatedProduct2.madeInCountry).isEqualTo("USA")
        with(updatedProduct2.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(tariffCode).isEqualTo("610433")
        }
    }

    @Test
    fun `brand1 cannot update products of brand2`() {
        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)

        val product1TariffUpdate = ProductTariffInformation(
            madeInCountry = "Canada",
            tariffInformationByOptionToken = mapOf(
                product.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "6103.22",
                    weightInPounds = 123.0,
                ),
            ),
        )
        val product2TariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                product2.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "6104.33",
                    weightInPounds = 123.0,
                ),
            ),
        )

        // brand1 user cannot update brand2 products
        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(
                    product2.token!! to product2TariffUpdate,
                ),
                brandToken = brand.token,
            )
        }.isMultipleNotFound("Products not found")

        // brand1 user cannot update mix of brand1 and brand2 products
        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(
                    product.token!! to product1TariffUpdate,
                    product2.token!! to product2TariffUpdate,
                ),
                brandToken = brand.token,
            )
        }.isMultipleNotFound("Products not found")

        // brand1 user cannot use brand2's token
        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(
                    product2.token!! to product2TariffUpdate,
                ),
                brandToken = brand2.token,
            )
        }.isSessionException()

        // brand1 user can update brand1 products
        brandUserTester.updateTariffInformation(
            tariffInformationByProductToken = mapOf(
                product.token!! to product1TariffUpdate,
            ),
            brandToken = brand.token,
        )
    }

    @Test
    fun `can bulk provide customs info for deleted products`() {
        val productToken = product.token!!
        val optionToken = product.options.single().token!!

        brandUserTester.deleteProduct(productToken)

        // assert things are deleted
        val deletedProduct = brandUserTester.allProducts.single()
        with(deletedProduct) {
            assertLifecycleState(SOFT_DELETED)
            options.single().assertLifecycleState(SOFT_DELETED)
        }

        val productTariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                optionToken to ProductOptionTariffInformation(
                    tariffCode = "6103.22",
                ),
            ),
        )

        val updatedProduct = brandUserTester.updateTariffInformation(
            tariffInformationByProductToken = mapOf(productToken to productTariffUpdate),
            brandToken = brand.token,
        ).single()

        val productWithUpdatedTariffInformation = brandUserTester.allProducts.single()
        with(productWithUpdatedTariffInformation) {
            assertThat(madeInCountry).isEqualTo("USA")
            assertThat(options.single().tariffCode).isEqualTo("610322")
        }

        with(productWithUpdatedTariffInformation.options.single().measurements!!) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
            assertThat(distanceUnit).isNull()
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }

        with(updatedProduct) {
            assertLifecycleState(SOFT_DELETED)
            assertThat(madeInCountry).isEqualTo("USA")
        }

        val option = updatedProduct.options.single()
        with(option) {
            assertLifecycleState(SOFT_DELETED)
            assertThat(tariffCode).isEqualTo("610322")
        }
        with(option.measurements!!) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
            assertThat(distanceUnit).isNull()
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }
    }

    @Test
    fun `bulk providing customs info does not set measurements if weight in pounds not specified`() {
        val productTariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                product.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "6103.22",
                ),
            ),
        )

        val products = brandUserTester.updateTariffInformation(
            tariffInformationByProductToken = mapOf(product.token!! to productTariffUpdate),
            brandToken = brand.token,
        )

        assertThat(products.single().madeInCountry).isEqualTo("USA")
        val productOption = products.single().options.single()
        assertThat(productOption.tariffCode).isEqualTo("610322")
        with(productOption.measurements!!) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
            assertThat(distanceUnit).isNull()
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }
    }

    @Test
    fun `bulk providing customs info throws if invalid tariff code`() {
        val productTariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                product.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "1234",
                    weightInPounds = 123.0,
                ),
            ),
        )

        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(product.token!! to productTariffUpdate),
                brandToken = brand.token,
            )
        }.isServiceException(HS6_TARIFF_CODE_UPDATE_EXCEPTION)
            .hasLocalizedMessageContaining("Please enter a valid HS6 Tariff Code.")
    }

    @Test
    fun `bulk providing customs info throws if invalid product token`() {
        val invalidProductToken = "${product.token}xxx"
        val productTariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                product.options.single().token!! to ProductOptionTariffInformation(
                    tariffCode = "1234.56",
                    weightInPounds = 123.0,
                ),
            ),
        )

        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(invalidProductToken to productTariffUpdate),
                brandToken = brand.token,
            )
        }.isNotFound().hasMessageContaining(invalidProductToken)
    }

    @Test
    fun `bulk providing customs info throws if invalid option token`() {
        val invalidOptionToken = "${product.options.single().token}xxx"
        val productTariffUpdate = ProductTariffInformation(
            madeInCountry = "USA",
            tariffInformationByOptionToken = mapOf(
                invalidOptionToken to ProductOptionTariffInformation(
                    tariffCode = "1234.56",
                    weightInPounds = 123.0,
                ),
            ),
        )

        assertThatThrownBy {
            brandUserTester.updateTariffInformation(
                tariffInformationByProductToken = mapOf(product.token!! to productTariffUpdate),
                brandToken = brand.token,
            )
        }.isBadRequest("$invalidOptionToken is not an option of product ${product.token}")
    }

    @Test
    fun `can update tariff information for a product after its expected ship date`() {
        val expectedShipDate = clock.currentDateTime().plusDays(30)
        val productWithUpdatedExpectedShipDate = brandUserTester.updateProduct(
            product.copy(
                expectedShipDate = expectedShipDate.millis,
                options = product.options.map { option ->
                    option.copy(
                        orderabilityType = ProductOption.OrderabilityType.PREORDER,
                        expectedShipDate = expectedShipDate.millis,
                    )
                },
            ).toBrandProductUpdate(),
        ).product!!

        val expectedShippingWindow = ShippingWindow.from(
            expectedShipDate = expectedShipDate.setTimeForPreorderDates(),
            expectedShipWindowDays = 0,
        )

        var updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedShipDate.options.single(),
            madeInCountry = "USA",
            tariffCode = "6103.22.0050",
            weight = Weight(weightValue = 123.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(getExpectedShippingWindow()).isEqualTo(expectedShippingWindow)
            assertThat(madeInCountry).isEqualTo("USA")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(tariffCode).isEqualTo("610322")
        }

        clock.advance(31, TimeUnit.DAYS)

        updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedShipDate.options.single(),
            madeInCountry = "CAN",
            tariffCode = "1234.56",
            weight = Weight(weightValue = 456.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(getExpectedShippingWindow()).isEqualTo(expectedShippingWindow)
            assertThat(madeInCountry).isEqualTo("CAN")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(456.0)
            assertThat(tariffCode).isEqualTo("123456")
        }
    }

    @Test
    fun `can update tariff information for a product during and after its expected ship window`() {
        val expectedShipDate = clock.currentDateTime().plusDays(30)
        val productWithUpdatedExpectedShipDate = brandUserTester.updateProduct(
            product.copy(
                expectedShipDate = expectedShipDate.millis,
                expectedShipWindowDays = 7,
                options = product.options.map { option ->
                    option.copy(
                        orderabilityType = ProductOption.OrderabilityType.PREORDER,
                        expectedShipDate = expectedShipDate.millis,
                        expectedShipWindowDays = 7,
                    )
                },
            ).toBrandProductUpdate(),
        ).product!!

        val expectedShippingWindow = ShippingWindow.from(
            expectedShipDate = expectedShipDate.setTimeForPreorderDates(),
            expectedShipWindowDays = 7,
        )

        var updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedShipDate.options.single(),
            madeInCountry = "USA",
            tariffCode = "6103.22.0050",
            weight = Weight(weightValue = 123.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(getExpectedShippingWindow()).isEqualTo(expectedShippingWindow)
            assertThat(madeInCountry).isEqualTo("USA")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(tariffCode).isEqualTo("610322")
        }

        clock.advance(31, TimeUnit.DAYS)

        updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedShipDate.options.single(),
            madeInCountry = "CAN",
            tariffCode = "1234.56",
            weight = Weight(weightValue = 456.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(getExpectedShippingWindow()).isEqualTo(expectedShippingWindow)
            assertThat(madeInCountry).isEqualTo("CAN")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(456.0)
            assertThat(tariffCode).isEqualTo("123456")
        }

        clock.advance(7, TimeUnit.DAYS)

        updatedProduct = brandUserTester.updateTariffInformation(
            productOption = product.options.single(),
            madeInCountry = "GBR",
            tariffCode = "4545.45",
            weight = Weight(weightValue = 789.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(getExpectedShippingWindow()).isEqualTo(expectedShippingWindow)
            assertThat(madeInCountry).isEqualTo("GBR")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(789.0)
            assertThat(tariffCode).isEqualTo("454545")
        }
    }

    @Test
    fun `can update tariff information for a product after its order-by date`() {
        val orderByDate = clock.currentDateTime().plusDays(30)
        val productWithUpdatedExpectedOrderByDate = brandUserTester.updateProduct(
            product.copy(
                orderByDate = orderByDate.millis,
            ).toBrandProductUpdate(),
        ).product!!

        var updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedOrderByDate.options.single(),
            madeInCountry = "USA",
            tariffCode = "6103.22.0050",
            weight = Weight(weightValue = 123.0, weightUnit = POUNDS),
        )
        assertThat(updatedProduct.orderByDate).isEqualTo(orderByDate.setTimeForPreorderDates().millis)
        assertThat(updatedProduct.madeInCountry).isEqualTo("USA")
        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(tariffCode).isEqualTo("610322")
        }

        clock.advance(31, TimeUnit.DAYS)

        updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedOrderByDate.options.single(),
            madeInCountry = "CAN",
            tariffCode = "1234.56",
            weight = Weight(weightValue = 456.0, weightUnit = POUNDS),
        )

        with(updatedProduct) {
            assertThat(this.orderByDate).isEqualTo(orderByDate.setTimeForPreorderDates().millis)
            assertThat(madeInCountry).isEqualTo("CAN")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(456.0)
            assertThat(tariffCode).isEqualTo("123456")
        }
    }

    @Test
    fun `tariff information updated using weightInPounds if filled out and weight otherwise`() {
        val orderByDate = clock.currentDateTime().plusDays(30)
        val productWithUpdatedExpectedOrderByDate = brandUserTester.updateProduct(
            product.copy(
                orderByDate = orderByDate.millis,
            ).toBrandProductUpdate(),
        ).product!!

        var updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedOrderByDate.options.single(),
            madeInCountry = "USA",
            tariffCode = "6103.22.0050",
            weight = Weight(weightValue = 123.0, weightUnit = POUNDS),
        )
        assertThat(updatedProduct.orderByDate).isEqualTo(orderByDate.setTimeForPreorderDates().millis)
        assertThat(updatedProduct.madeInCountry).isEqualTo("USA")
        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(123.0)
            assertThat(tariffCode).isEqualTo("610322")
        }

        clock.advance(31, TimeUnit.DAYS)

        updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedOrderByDate.options.single(),
            madeInCountry = "CAN",
            tariffCode = "1234.56",
            weight = Weight(456.0, POUNDS),
        )

        with(updatedProduct) {
            assertThat(this.orderByDate).isEqualTo(orderByDate.setTimeForPreorderDates().millis)
            assertThat(madeInCountry).isEqualTo("CAN")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(456.0)
            assertThat(measurements!!.massUnit).isEqualTo(POUNDS)
            assertThat(tariffCode).isEqualTo("123456")
        }
    }

    @Test
    fun `updateTariffInformation uses weight if both weightInPounds and weight is passed`() {
        val orderByDate = clock.currentDateTime().plusDays(30)
        val productWithUpdatedExpectedOrderByDate = brandUserTester.updateProduct(
            product.copy(
                orderByDate = orderByDate.millis,
            ).toBrandProductUpdate(),
        ).product!!

        val updatedProduct = brandUserTester.updateTariffInformation(
            productOption = productWithUpdatedExpectedOrderByDate.options.single(),
            madeInCountry = "USA",
            tariffCode = "6103.22.0050",
            weight = Weight(weightValue = 456.0, weightUnit = POUNDS),
            weightInPounds = 123.0,
        )

        with(updatedProduct) {
            assertThat(this.orderByDate).isEqualTo(orderByDate.setTimeForPreorderDates().millis)
            assertThat(madeInCountry).isEqualTo("USA")
        }

        with(updatedProduct.options.single()) {
            assertThat(measurements!!.weight).isEqualTo(456.0)
            assertThat(measurements!!.massUnit).isEqualTo(POUNDS)
            assertThat(tariffCode).isEqualTo("610322")
        }
    }
}
