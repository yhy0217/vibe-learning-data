package com.faire.catalogs.products

import com.faire.api.hasLocalizedMessage
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isServiceException
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductOrderabilityCountsCalculator
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.findPrice
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.events.TestEventRecorder
import com.faire.persistence.Transactor
import com.faire.preorder.PreorderConstants
import com.faire.product.ProductBuilder
import com.faire.product.addToVariationMap
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.product.getOption
import com.faire.product.redOption
import com.faire.product.setTimeForPreorderDates
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val OPTIONS_UPDATE_MASK = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
@Suppress("LargeClass")
internal class CatalogsProductOptionsOrderabilityTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productOrderabilityCountsCalculator: ProductOrderabilityCountsCalculator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `preorder product option cannot be backordered`() {
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName("Preorder Product")
                .addProductOption(
                    productVariants = listOf(ProductVariation("default", "default")),
                    brandCode = "1A1A1A",
                ) {
                    lifecycleState(Product.LifecycleState.PUBLISHED)
                    state(Product.State.SALES_PAUSED)
                    orderabilityType(PREORDER)
                    expectedShipDate(clock.currentTimeMillis())
                    backorderedUntilDate(clock.currentTimeMillis() + 100000)
                }
                .build(brand)
        }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(PRE_ORDERABLE_CANNOT_BE_BACKORDERED)
            .hasLocalizedMessage(PRE_ORDERABLE_CANNOT_BE_BACKORDERED.localizedMessage())
    }

    @Test
    fun `mixed product can have backordered ats options`() {
        val backorderedUntilDate = clock.currentTimeMillis() + 100000

        val mixedProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), IMMEDIATE) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(backorderedUntilDate)
            }
            .build(brand)

        with(mixedProduct) {
            assertThat(this.backorderedUntilDate).isNull()
            assertThat(preorderable).isTrue()
            assertThat(getOption("S").backorderedUntilDate).isNull()
            assertThat(getOption("M").backorderedUntilDate).isEqualTo(backorderedUntilDate)
        }
    }

    @Test
    fun `throw when option has non-null stopSellingAt and true keepActivePastOrderByDate and option-level preorders enabled for all brands`() {
        assertThatThrownBy {
            productBuilderProvider.get()
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "S")),
                    orderabilityType = PREORDER,
                    expectedShipDate = clock.currentDateTime().plusDays(30),
                    expectedShipWindowDays = 10,
                    stopSellingAt = clock.currentDateTime().plusDays(1),
                )
                .setKeepActivePastOrderByDate(true)
                .build(brand)
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.CONFLICTING_ATTRIBUTES)
            .hasLocalizedMessage(
                localizedMessage = LocalizedMessage(
                    localizationKey = "product.validation.conflicting_attributes",
                ),
            )
    }

    @Test
    fun `passing updated orderability values without specifying mask parameters causes no changes`() {
        val originalBackorderedUntilDate = clock.currentTimeMillis() + 100000

        val product = productBuilderProvider.get()
            .setName("Preorder Product")
            .setBackorderedUntilDate(originalBackorderedUntilDate)
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(originalBackorderedUntilDate)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                brandCode = "1B1B1B",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(originalBackorderedUntilDate)
            }
            .build(brand)
            .toBrandProductUpdate()

        val updatedOptions = product.options.map { option ->
            option.copy(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::lifecycleState)
                    .build(),
            )
        }

        val preorderProduct = brandUser.updateProduct(
            product.copy(updateMask = OPTIONS_UPDATE_MASK, options = updatedOptions),
        ).product!!

        with(preorderProduct) {
            assertThat(options).allMatch { it.backorderedUntilDate == originalBackorderedUntilDate }
            assertThat(options)
                .allMatch { it.orderabilityType == IMMEDIATE }
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }
    }

    @Test
    fun `backordered ats product option can be converted to preorder`() {
        val product = productBuilderProvider.get()
            .setName("Preorder Product")
            .setBackorderedUntilDate(clock.currentTimeMillis() + 100000)
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(clock.currentTimeMillis() + 100000)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                brandCode = "1B1B1B",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(clock.currentTimeMillis() + 100000)
            }
            .build(brand)
            .toBrandProductUpdate()

        val updatedOptions = product.options.map { option ->
            option.copy(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::backorderedUntilDate)
                    .add(BrandProductOptionUpdate::orderabilityType)
                    .add(BrandProductOptionUpdate::expectedShipDate)
                    .build(),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10).millis,
            )
        }

        val preorderProduct = brandUser.updateProduct(
            product.copy(updateMask = OPTIONS_UPDATE_MASK, options = updatedOptions),
        ).product!!

        with(preorderProduct) {
            assertThat(options).allMatch { it.backorderedUntilDate == null }
            assertThat(options)
                .allMatch { it.orderabilityType == PREORDER }
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }
    }

    @Test
    fun `preorder options cannot be updated to be backordered`() {
        val preorderProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER)
            .build(brand)
            .toBrandProductUpdate()

        val updatedProduct = brandUser.updateProduct(
            preorderProduct.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = preorderProduct.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .add(BrandProductOptionUpdate::state)
                            .build(),
                        backorderedUntilDate = clock.currentTimeMillis() + 100000,
                        state = Product.State.SALES_PAUSED,
                    )
                },
            ),
        ).product!!

        assertThat(updatedProduct.backorderedUntilDate).isNull()
        assertThat(updatedProduct.options.single().backorderedUntilDate).isNull()
    }

    @Test
    fun `allow brands to clear backordered date when OOS`() {
        // Create a product with an IMMEDIATE option that has backorderedUntilDate set and no inventory
        val backorderedUntilDate = clock.currentDateTime().plusDays(1).millis
        val product = productBuilderProvider.get()
            .setName("Backordered Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(backorderedUntilDate)
                availableUnits(0)
            }
            .build(brand)
            .toBrandProductUpdate()

        // Clear backorderedUntilDate while staying OOS
        val updatedOptions = product.options.map { option ->
            option.copy(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::backorderedUntilDate)
                    .build(),
                backorderedUntilDate = null,
            )
        }

        val updatedProduct = brandUser.updateProduct(
            product.copy(updateMask = OPTIONS_UPDATE_MASK, options = updatedOptions),
        ).product!!

        assertThat(updatedProduct.options.single().backorderedUntilDate).isNull()
    }

    @Test
    fun `OOS product can be updated to preorderable`() {
        val futureBackorderDate = clock.currentDateTime().plusDays(1).millis
        val product = productBuilderProvider.get()
            .setName("Backordered Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(futureBackorderDate)
                availableUnits(0)
            }
            .build(brand)
            .toBrandProductUpdate()

        assertThat(product.options.single().backorderedUntilDate).isEqualTo(futureBackorderDate)

        // Update to PREORDER with backorderedUntilDate=null -> replicates original bug scenario
        val updatedOptions = product.options.map { option ->
            option.copy(
                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                    .add(BrandProductOptionUpdate::backorderedUntilDate)
                    .add(BrandProductOptionUpdate::orderabilityType)
                    .add(BrandProductOptionUpdate::expectedShipDate)
                    .build(),
                orderabilityType = PREORDER,
                backorderedUntilDate = null,
                expectedShipDate = clock.currentDateTime().plusDays(10).millis,
            )
        }

        val preorderProduct = brandUser.updateProduct(
            product.copy(updateMask = OPTIONS_UPDATE_MASK, options = updatedOptions),
        ).product!!

        with(preorderProduct.options.single()) {
            assertThat(backorderedUntilDate).isNull()
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(clock.currentDateTime().plusDays(10).setTimeForPreorderDates().millis)
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `allow brands to set backorder date again after clearing it`() {
        // Create IMMEDIATE option with backorderedUntilDate
        val initialBackorderDate = clock.currentDateTime().plusDays(1).millis
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(initialBackorderDate)
                availableUnits(0)
            }
            .build(brand)

        assertThat(product.options.single().backorderedUntilDate).isEqualTo(initialBackorderDate)

        // Clear the backorder date
        val productUpdate = product.toBrandProductUpdate()
        val clearedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = productUpdate.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .build(),
                        backorderedUntilDate = null,
                    )
                },
            ),
        ).product!!

        assertThat(clearedProduct.options.single().backorderedUntilDate).isNull()

        // Set backorder date again to a new value in the future
        val newBackorderDate = clock.currentDateTime().plusDays(2).millis
        val clearedProductUpdate = clearedProduct.toBrandProductUpdate()
        val reSetProduct = brandUser.updateProduct(
            clearedProductUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = clearedProductUpdate.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .build(),
                        backorderedUntilDate = newBackorderDate,
                    )
                },
            ),
        ).product!!

        with(reSetProduct.options.single()) {
            assertThat(backorderedUntilDate).isEqualTo(newBackorderDate)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `clearing already-null backorder date is idempotent`() {
        // Create IMMEDIATE option WITHOUT backorderedUntilDate
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.FOR_SALE)
                availableUnits(10)
            }
            .build(brand)
            .toBrandProductUpdate()

        assertThat(product.options.single().backorderedUntilDate).isNull()

        // Explicitly clear the already-null backorder date
        val updatedProduct = brandUser.updateProduct(
            product.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = product.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .build(),
                        backorderedUntilDate = null,
                    )
                },
            ),
        ).product!!

        with(updatedProduct.options.single()) {
            assertThat(backorderedUntilDate).isNull()
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    fun `past backorder dates are automatically cleared when updating product`() {
        // Create product with a future backorder date
        val futureBackorderDate = clock.currentDateTime().plusDays(1).millis
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.SALES_PAUSED)
                backorderedUntilDate(futureBackorderDate)
                availableUnits(0)
            }
            .build(brand)

        assertThat(product.options.single().backorderedUntilDate).isEqualTo(futureBackorderDate)

        // Update with a past backorder date - should be auto-cleared
        val pastBackorderDate = clock.currentDateTime().minusDays(1).millis
        val productUpdate = product.toBrandProductUpdate()
        val updatedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = productUpdate.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .build(),
                        backorderedUntilDate = pastBackorderDate,
                    )
                },
            ),
        ).product!!

        // Past date should be automatically cleared during update
        with(updatedProduct.options.single()) {
            assertThat(backorderedUntilDate).isNull()
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `preorder product option needs expected ship date`() {
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName("Preorder Product")
                .addProductOption(
                    productVariants = listOf(ProductVariation("default", "default")),
                    brandCode = "1A1A1A",
                ) {
                    orderabilityType(PREORDER)
                    expectedShipDate(null)
                }
                .build(brand)
        }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
            .hasLocalizedMessage(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE.localizedMessage())
    }

    @Test
    fun `preorder product option needs expected ship date in update`() {
        val product = productBuilderProvider.get()
            .setName("Preorder Product")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
            )
            .build(brand)
            .toBrandProductUpdate()

        val productWithNullExpectedShipDate = product.copy(
            updateMask = OPTIONS_UPDATE_MASK,
            options = listOf(
                product.getOption("S").copy(
                    updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                        .add(BrandProductOptionUpdate::backorderedUntilDate)
                        .add(BrandProductOptionUpdate::expectedShipDate)
                        .build(),
                    expectedShipDate = null,
                ),
            ),
        )

        assertThatThrownBy { brandUser.updateProduct(productWithNullExpectedShipDate) }
            .isServiceException(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
            .hasLocalizedMessageContaining("Product that is preorderable needs an expected ship date")
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for mixed orderabilityTypes between options`() {
        val preorderableProduct = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, preorderableProduct.token!!)
            val dbProductOption = dbProduct.getNonDeletedOptions().single { it.getUntranslatedName() == "red" }
            dbProductOption.orderability.orderabilityType = PREORDER
            dbProductOption.orderability.expectedShipDate = clock.currentDateTime().plusDays(30)
            dbProductOption.orderability.expectedShipWindowDays = 5
            dbProductOption.stopSellingAt = clock.currentDateTime().plusDays(30)
            session.update(dbProductOption)

            with(productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)) {
                assertThat(preorderableOptionsCount).isEqualTo(1)
                assertThat(immediatelyOrderableOptionsCount).isEqualTo(1)
            }
        }
    }

    @Test
    fun `productOrderabilityCounts and hasMixedShipDates are consistent for mixed products`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val expectedShipDateForBlue = clock.currentDateTime().plusDays(30)

        val mixedProduct = createColorOrderabilityProductProto(
            keepActivePastOrderByDate = false,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            colorOptions = listOf(
                ColorOptionOrderability("red", IMMEDIATE),
                ColorOptionOrderability("blue", PREORDER, expectedShipDateForBlue, 20),
            ),
        )
        val createdProduct = brandUser.createProduct(mixedProduct).product!!
        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(brandToken).isEqualTo(brandUser.brandToken)
            assertThat(productToken).isEqualTo(createdProduct.token!!)
            assertThat(path).isEqualTo("/create-mixed-shipping-product/${brandUser.brandToken}/${createdProduct.token}")
        }

        with(createdProduct) {
            assertThat(expectedShipDate).isEqualTo(expectedShipDateForBlue.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays).isEqualTo(20)

            val orderabilityCounts = productOrderabilityCounts!!
            assertThat(orderabilityCounts.immediatelyOrderableOptionsCount).isEqualTo(1)
            assertThat(orderabilityCounts.preorderableOptionsCount).isEqualTo(1)
            assertThat(hasMixedShipDates).isTrue()
        }

        // now it's only 1 Preorder Option
        brandUser.deleteProductOption(
            productToken = createdProduct.token!!,
            optionToken = createdProduct.getOption("red").token!!,
        )

        val updatedProduct = brandUser.getProduct(createdProduct.token!!)
        with(updatedProduct) {
            val orderabilityCounts = productOrderabilityCounts!!
            assertThat(orderabilityCounts.immediatelyOrderableOptionsCount).isEqualTo(0)
            assertThat(orderabilityCounts.preorderableOptionsCount).isEqualTo(1)
            assertThat(hasMixedShipDates).isFalse()
        }

        // now we'll add another preorder option with a different shipping schedule
        val expectedShipDateForBlack = clock.currentDateTime().plusDays(40) // 10 days after blue
        val newOption = updatedProduct.getOption("blue").copy(
            token = null,
            variations = listOf(ProductVariation("color", "Black")),
            expectedShipDate = expectedShipDateForBlack.millis,
            expectedShipWindowDays = 30, // will extend the overall window by 20 days
        )

        val multiplePreordersProduct = brandUser.updateProduct(
            updatedProduct.run {
                val productUpdate = toBrandProductUpdate()
                productUpdate
                    .copy(
                        updateMask = FieldMaskBuilder<BrandProductUpdate>()
                            .add(BrandProductUpdate::options)
                            .add(BrandProductUpdate::variationMap)
                            .build(),
                        options = productUpdate.options + newOption.toBrandProductOptionUpdate(),
                    )
                    .addToVariationMap("color", "Black")
            },
        ).product!!
        with(multiplePreordersProduct) {
            assertThat(expectedShipDate).isEqualTo(expectedShipDateForBlue.setTimeForPreorderDates().millis) // blue ships earlier
            assertThat(expectedShipWindowDays).isEqualTo(40) // black causes aggregate window to increase

            val orderabilityCounts = productOrderabilityCounts!!
            assertThat(orderabilityCounts.immediatelyOrderableOptionsCount).isEqualTo(0)
            assertThat(orderabilityCounts.preorderableOptionsCount).isEqualTo(2L)
            assertThat(hasMixedShipDates).isTrue()
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for all immediately available`() {
        val product = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(product.options.size.toLong())
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for draft product - immediately available`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(1)
        }

        val productUpdate = product.toBrandProductUpdate()
        val publishedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .add(BrandProductUpdate::taxonomyType)
                    .build(),
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyType = serviceEventFixture.fakeTaxonomyType(),
            ),
        ).product!!

        with(publishedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(1)
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for draft product - preorderable`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val product = productBuilderProvider.get()
            .makePreorderable()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
            )
            .build(brand)

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(1)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(0)
        }

        val productUpdate = product.toBrandProductUpdate()
        val publishedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .add(BrandProductUpdate::taxonomyType)
                    .build(),
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Coffee Beans").toTaxonomyType(),
            ),
        ).product!!

        with(publishedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(1)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(0)
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for custom product - immediately available`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = IMMEDIATE,
            )
            .setMerchandisingType(Product.MerchandisingType.CUSTOM)
            .build(brand)

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(1)
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for custom product - preorderable`() {
        val product = productBuilderProvider.get()
            .makePreorderable()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
            )
            .setMerchandisingType(Product.MerchandisingType.CUSTOM)
            .build(brand)

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(1)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(0)
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for all preorderable`() {
        val preorderableProduct = productBuilderProvider.get()
            .makePreorderable()
            .addVariations("color", "red", "blue")
            .build(brand)

        with(preorderableProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(preorderableProduct.options.size.toLong())
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(0)
        }
    }

    @Test
    fun `productOrderabilityCounts are properly calculated when options are added`() {
        val product = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        val optionsCount = product.options.size.toLong()

        assertThat(product.hasMixedShipDates).isFalse()
        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount)
        }

        val productUpdate = product.toBrandProductUpdate()
        val newOption = ProductOption(
            variations = listOf(ProductVariation("color", "Black")),
            wholesalePriceCents = product.getOption("red").findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents!!,
            retailPriceCents = product.getOption("red").findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents!!,
        ).toBrandProductOptionUpdate()

        val updatedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .add(BrandProductUpdate::variationMap)
                    .build(),
                options = productUpdate.options + newOption,
            )
                .addToVariationMap("color", "Black"),
        ).product!!

        assertThat(updatedProduct.hasMixedShipDates).isFalse()
        with(updatedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount + 1)
        }
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated when options are deleted`() {
        val product = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        val optionsCount = product.options.size.toLong()

        assertThat(product.hasMixedShipDates).isFalse()
        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount)
        }

        brandUser.deleteProductOption(product.token!!, product.redOption().token!!)

        val updatedProduct = brandUser.getProduct(product.token!!)

        assertThat(updatedProduct.hasMixedShipDates).isFalse()
        with(updatedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount - 1)
        }
    }

    @Test
    fun `productOrderabilityCounts are properly calculated when options are taken off of sale`() {
        val product = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        val optionsCount = product.options.size.toLong()

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount)
        }

        val productUpdate = product.toBrandProductUpdate()
        val updatedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = listOf(
                    productUpdate.getOption("red").copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .add(BrandProductOptionUpdate::state)
                            .build(),
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        state = Product.State.SALES_PAUSED,
                    ),
                ),
            ),
        ).product!!

        with(updatedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount - 1)
        }
    }

    @Test
    fun `productOrderabilityCounts are properly calculated when all options are taken off of sale`() {
        val product = productBuilderProvider.get()
            .addVariations("color", "red", "blue")
            .build(brand)

        val optionsCount = product.options.size.toLong()

        with(product.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(optionsCount)
        }

        val productUpdate = product.toBrandProductUpdate()
        val updatedProduct = brandUser.updateProduct(
            productUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = listOf(
                    productUpdate.getOption("red").copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .add(BrandProductOptionUpdate::state)
                            .build(),
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        state = Product.State.SALES_PAUSED,
                    ),
                    productUpdate.getOption("blue").copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .add(BrandProductOptionUpdate::state)
                            .build(),
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        state = Product.State.SALES_PAUSED,
                    ),
                ),
            ),
        ).product!!

        with(updatedProduct.productOrderabilityCounts!!) {
            assertThat(preorderableOptionsCount).isEqualTo(0)
            assertThat(immediatelyOrderableOptionsCount).isEqualTo(0)
        }
    }

    @Test
    fun `can create open sizing or case pack products with varying option orderabilities`() {
        val expectedShipDateToUse = clock.currentDateTime().plusDays(30)
        val expectedShipWindowDaysToUse = 5L

        val openSizingProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "S")),
                PREORDER,
                expectedShipDate = expectedShipDateToUse,
                expectedShipWindowDays = expectedShipWindowDaysToUse.toInt(),
            )
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), IMMEDIATE)
            .setPerStyleMinOrderQuantity(2L)
            .setUnitMultiplier(1L)
            .build(brand)

        val validateUpdatedProduct = { product: Product ->
            with(product) {
                assertThat(preorderable).isTrue()
                assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
                assertThat(expectedShipWindowDays!!).isEqualTo(expectedShipWindowDaysToUse)
            }
            with(product.getOption("M")) {
                assertThat(orderabilityType).isEqualTo(IMMEDIATE)
                assertThat(expectedShipDate).isNull()
                assertThat(expectedShipWindowDays).isNull()
            }
            with(product.getOption("S")) {
                assertThat(orderabilityType).isEqualTo(PREORDER)
                assertThat(expectedShipDate).isEqualTo(expectedShipDateToUse.setTimeForPreorderDates().millis)
                assertThat(expectedShipWindowDays).isEqualTo(expectedShipWindowDaysToUse)
            }
        }

        with(openSizingProduct) {
            assertThat(perStyleMinOrderQuantity).isEqualTo(2L)
            assertThat(unitMultiplier).isEqualTo(1)
            assertThat(minOrderQuantity).isEqualTo(0)
        }

        validateUpdatedProduct(openSizingProduct)

        val casePackProduct = brandUser.updateProduct(
            openSizingProduct.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::perStyleMinOrderQuantity)
                    .add(BrandProductUpdate::minOrderQuantity)
                    .build(),
                perStyleMinOrderQuantity = 0L,
                minOrderQuantity = 4L,
            ),
        ).product!!

        with(casePackProduct) {
            assertThat(perStyleMinOrderQuantity).isEqualTo(0)
            assertThat(unitMultiplier).isEqualTo(1)
            assertThat(minOrderQuantity).isEqualTo(4L)
        }

        validateUpdatedProduct(casePackProduct)
    }

    @Test
    fun `keepActivePastOrderByDate is true when all options are preorderable and stopSellingAt is null`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName("Fake Taxonomy")
        val mixedShippingWindowProduct = createColorOrderabilityProductProto(
            lifecycleState = Product.LifecycleState.PUBLISHED,
            colorOptions = listOf(
                ColorOptionOrderability("red", PREORDER, clock.currentDateTime(), 10),
                ColorOptionOrderability("green", PREORDER, clock.currentDateTime(), 20),
                ColorOptionOrderability("blue", IMMEDIATE),
            ),
        )

        val product = brandUser.createProduct(mixedShippingWindowProduct).product!!
        assertThat(product.keepActivePastOrderByDate).isTrue()
        assertThat(product.options).allMatch { it.stopSellingAt == null }
    }

    @Test
    fun `setting stopSellingAt succeeds when keepActivePastOrderByDate is true but not in the update mask (FD-342338)`() {
        // Regression test: SPE bulk editor sends option updates that set stopSellingAt while keepActivePastOrderByDate
        // is absent from the product update mask (stale proto value true). The update must succeed and the
        // Calculator must recompute keepActivePastOrderByDate = false from the new option state.
        val shipDate = clock.currentDateTime().plusDays(30)
        val newStopSellingAt = clock.currentDateTime().plusDays(14)

        val preorderProduct = productBuilderProvider.get()
            .setName("Preorder Product")
            .setKeepActivePastOrderByDate(true)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = shipDate,
            )
            .build(brand)

        assertThat(preorderProduct.keepActivePastOrderByDate).isTrue()
        assertThat(preorderProduct.options).allMatch { it.stopSellingAt == null }

        // Build the update mimicking the SPE bulk editor: product mask contains lifecycleState + options
        // but NOT keepActivePastOrderByDate. The proto still carries keepActivePastOrderByDate = true.
        val productProtoWithStaleValue = preorderProduct.toBrandProductUpdate()
        val optionUpdate = productProtoWithStaleValue.getOption("S").copy(
            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                .add(BrandProductOptionUpdate::lifecycleState)
                .add(BrandProductOptionUpdate::expectedShipDate)
                .add(BrandProductOptionUpdate::expectedShipWindowDays)
                .add(BrandProductOptionUpdate::stopSellingAt)
                .build(),
            stopSellingAt = newStopSellingAt.millis,
        )
        val productMaskWithoutKeepActive = FieldMaskBuilder<BrandProductUpdate>()
            .add(BrandProductUpdate::lifecycleState)
            .add(BrandProductUpdate::options)
            .build()

        val updatedProduct = brandUser.updateProduct(
            productProtoWithStaleValue.copy(
                updateMask = productMaskWithoutKeepActive,
                options = listOf(optionUpdate),
            ),
        ).product!!

        assertThat(updatedProduct.keepActivePastOrderByDate).isFalse()
        assertThat(updatedProduct.options).allMatch { it.stopSellingAt == newStopSellingAt.setTimeForPreorderDates().millis }
    }

    @Test
    fun `ats product is created when orderabilityType is not set`() {
        taxonomyTypeTestUtils.createTaxonomyTypeWithName("Fake Taxonomy")
        val atsProduct = createColorOrderabilityProductProto(
            lifecycleState = Product.LifecycleState.PUBLISHED,
            colorOptions = listOf(
                ColorOptionOrderability("red", orderabilityType = null),
                ColorOptionOrderability("green", orderabilityType = null),
                ColorOptionOrderability("blue", orderabilityType = null),
            ),
        )

        val product = brandUser.createProduct(atsProduct).product!!
        assertThat(product.preorderable).isFalse()
        assertThat(product.options).allMatch { it.orderabilityType == IMMEDIATE }
    }

    @Test
    fun `option expectedShipDate cannot be before stopSellingAt`() {
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName("Preorder Product")
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "S")),
                    orderabilityType = PREORDER,
                    expectedShipDate = clock.currentDateTime().plusDays(60),
                    stopSellingAt = clock.currentDateTime().plusDays(100),
                )
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "M")),
                    orderabilityType = PREORDER,
                )
                .build(brand)
        }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE)
            .hasLocalizedMessage(EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE.localizedMessage())
    }

    @Test
    fun `publishing a single-option product republishes its draft option before post-write validation`() {
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName("Past Ship Date Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .addOrderabilityProductOption(
                    productVariants = listOf(),
                    orderabilityType = PREORDER,
                    expectedShipDate = clock.currentDateTime().minusDays(1),
                ) {
                    lifecycleState(Product.LifecycleState.DRAFT)
                }
                .build(brand)
        }
            .isInstanceOf(ProductValidationException::class.java)
            .hasMessageContaining(EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST.name)
            .hasMessageContaining("Expected starting ship date must be in the future")
    }

    @Test
    fun `cannot update preorder product with invalid expectedShipDate values`() {
        // Option S has expectedShipDate after Option M to ensure validation occurs at the option-level. This is because
        // the product-level expectedShipDate is set based off the smallest expectedShipDate
        val preorderProduct = productBuilderProvider.get()
            .setName("Preorder Product")
            .setKeepActivePastOrderByDate(true)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(60),
            )
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER)
            .build(brand)

        val preorderProductUpdate = preorderProduct.toBrandProductUpdate()

        assertThatThrownBy {
            brandUser.updateProduct(
                preorderProductUpdate.copy(
                    updateMask = OPTIONS_UPDATE_MASK,
                    options = listOf(
                        preorderProductUpdate.getOption("S").copy(
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::backorderedUntilDate)
                                .add(BrandProductOptionUpdate::expectedShipWindowDays)
                                .build(),
                            expectedShipWindowDays = -100L,
                        ),
                        preorderProductUpdate.getOption("M"),
                    ),
                ),
            )
        }
            .isServiceException(ProductValidationException.Type.EXPECTED_SHIP_DATE_END_IS_BEFORE_START)
            .hasLocalizedMessageContaining("Expected shipping date is before starting date")

        // Activation && historic expected ship date
        val oneDayInThePast = clock.currentDateTime().minusDays(1)
        assertThatThrownBy {
            brandUser.updateProduct(
                preorderProductUpdate.copy(
                    updateMask = OPTIONS_UPDATE_MASK,
                    options = listOf(
                        preorderProductUpdate.getOption("S").copy(
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::backorderedUntilDate)
                                .add(BrandProductOptionUpdate::expectedShipDate)
                                .build(),
                            expectedShipDate = oneDayInThePast.millis,
                        ),
                        preorderProductUpdate.getOption("M"),
                    ),
                ),
            )
        }
            .isServiceException(EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST)
            .hasLocalizedMessageContaining("Expected starting ship date must be in the future")

        val updatedProduct = brandUser.updateProduct(
            preorderProductUpdate.copy(
                updateMask = OPTIONS_UPDATE_MASK,
                options = listOf(
                    preorderProductUpdate.getOption("S").copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .add(BrandProductOptionUpdate::expectedShipDate)
                            .build(),
                        lifecycleState = Product.LifecycleState.UNPUBLISHED,
                        expectedShipDate = oneDayInThePast.millis,
                    ),
                    preorderProductUpdate.getOption("M"),
                ),
            ),
        ).product!!
        assertThat(updatedProduct.getOption("S").lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
        assertThat(updatedProduct.expectedShipDate).isEqualTo(updatedProduct.getOption("M").expectedShipDate)

        val updatedProductUpdate = updatedProduct.toBrandProductUpdate()
        assertThatThrownBy {
            brandUser.updateProduct(
                updatedProductUpdate.copy(
                    updateMask = OPTIONS_UPDATE_MASK,
                    options = listOf(
                        updatedProductUpdate.getOption("S").copy(
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::lifecycleState)
                                .build(),
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                        updatedProductUpdate.getOption("M"),
                    ),
                ),
            )
        }
            .isServiceException(EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST)
            .hasLocalizedMessageContaining("Expected starting ship date must be in the future")

        // 1 Year future ship date
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName("Preorder Product")
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "S")),
                    orderabilityType = PREORDER,
                    expectedShipDate = clock.currentDateTime().plusYears(2).plusDays(1),
                )
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "M")),
                    orderabilityType = PREORDER,
                )
                .build(brand)
        }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product.validation.expected_ship_date_end_too_far_into_the_future",
                    PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER,
                ),
            )
    }

    private fun createColorOrderabilityProductProto(
        orderByDate: DateTime? = null,
        keepActivePastOrderByDate: Boolean? = null,
        colorOptions: List<ColorOptionOrderability>,
        lifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
        unitMultiplier: Long = 6L,
    ): Product {
        val image = Image(url = "https://www.image.com")
        val optionPrice = ProductOption.Price(
            wholesalePrice = moneyOf(2_00, CurrencyUnit.USD),
            retailPrice = moneyOf(4_00, CurrencyUnit.USD),
            geoConstraint = GeoConstraint(ISO3166Alpha3.USA),
        )

        val colors = colorOptions.map { it.color }
        return Product(
            lifecycleState = lifecycleState,
            orderByDate = orderByDate?.millis,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
            brandToken = brand.token.id,
            name = "product",
            variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("color", colors))),
            options = colorOptions.map { colorOption ->
                ProductOption(
                    prices = listOf(optionPrice),
                    images = listOf(image),
                    variations = listOf(ProductVariation("color", colorOption.color)),
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    orderabilityType = colorOption.orderabilityType,
                    expectedShipDate = colorOption.expectedShipDate?.millis,
                    expectedShipWindowDays = colorOption.expectedShipWindowDays,
                    stopSellingAt = colorOption.stopSellingAt?.millis,
                )
            },
            images = listOf(image),
            unitMultiplier = unitMultiplier,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )
    }

    private class ColorOptionOrderability(
        val color: String,
        val orderabilityType: ProductOption.OrderabilityType?,
        var expectedShipDate: DateTime? = null,
        var expectedShipWindowDays: Long? = null,
        val stopSellingAt: DateTime? = null,
    )
}
