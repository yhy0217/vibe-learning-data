package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.Country.CAN
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.PrePackProductBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.common.toCurrencyUnit
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest.AddToCartItem
import com.faire.proto.carts.ComputeExpectedAddToCartAmountResponse.AddToCartItemPrice
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.retailers.RetailerEvent
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ComputeExpectedAddToCartAmountTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Test
    fun `compute expected add to cart amount throws errors`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUserTester.computeExpectedAddToCartAmount(
                request = ComputeExpectedAddToCartAmountRequest(),
            )
        }.isBadRequest("At least one item must be provided in the request")

        assertThatThrownBy {
            retailerUserTester.computeExpectedAddToCartAmount(
                request = ComputeExpectedAddToCartAmountRequest(
                    addToCartItems = listOf(
                        AddToCartItem(
                            productOptionToken = "po_123abc",
                            quantity = -1,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Quantity must be non-negative")

        assertThatThrownBy {
            retailerUserTester.computeExpectedAddToCartAmount(
                request = ComputeExpectedAddToCartAmountRequest(
                    addToCartItems = listOf(
                        AddToCartItem(
                            productOptionToken = "po_123abc",
                            productCollectionToken = "pc_123abc",
                            quantity = 1,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Either productOptionToken or productCollectionToken must be provided, but not both")

        assertThatThrownBy {
            retailerUserTester.computeExpectedAddToCartAmount(
                request = ComputeExpectedAddToCartAmountRequest(
                    addToCartItems = listOf(
                        AddToCartItem(
                            quantity = 1,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Either productOptionToken or productCollectionToken must be provided, but not both")
    }

    @Test
    fun `cannot compute expected add to cart amount for draft item`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val draftProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        val draftProductOption = testSetupHelper.createProductOption(
            productToken = draftProduct.token,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        assertThatThrownBy {
            retailerUserTester.computeExpectedAddToCartAmount(
                request = ComputeExpectedAddToCartAmountRequest(
                    addToCartItems = listOf(
                        AddToCartItem(
                            productOptionToken = draftProductOption.token.id,
                            quantity = 1,
                        ),
                    ),
                ),
            )
        }.isNotFound()
    }

    @Test
    fun `compute expected add to cart amount for a single item`() {
        val brand = brandBuilderProvider.get().build()
        val retailerUserTester = retailerUserTesterFactory.create()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = productOption.token.id,
            quantity = product.unitMultiplier,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        assertThat(productOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(20_00L, "USD"))
        assertThat(product.unitMultiplier).isEqualTo(6)

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(120_00L, "USD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(120_00L, "USD"),
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for a single item for CAN retailers`() {
        conversionRateRetriever.configureRate(USD, CAD, 1.5)

        val brand = brandBuilderProvider.get().build()
        val retailerUserTester = retailerUserTesterFactory.create(country = CAN, currency = CAD)
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = productOption.token.id,
            quantity = product.unitMultiplier,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        assertThat(productOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(20_00L, "USD"))
        assertThat(product.unitMultiplier).isEqualTo(6)

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(180_00L, "CAD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(180_00L, "CAD"), // 20_00L USD * 1.5 * 6 = 180_00L CAD
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `compute expected add to cart amount for multiple item options`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val itemWithRedColor = AddToCartItem(
            productOptionToken = red.token.id,
            quantity = 3,
        )
        val itemWithGreenColor = AddToCartItem(
            productOptionToken = green.token.id,
            quantity = 6,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemWithRedColor, itemWithGreenColor),
            ),
        )

        assertThat(red.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))
        assertThat(green.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(135_00L, "USD")) // 15_00L * 3 + 15_00L * 6
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemWithRedColor,
                    totalItemPrice = FaireMoney(45_00L, "USD"), // 15_00L * 3
                ),
                AddToCartItemPrice(
                    addToCartItem = itemWithGreenColor,
                    totalItemPrice = FaireMoney(90_00L, "USD"), // 15_00L * 6
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `compute expected add to cart amount for multiple item options for CAN retailers`() {
        conversionRateRetriever.configureRate(USD, CAD, 1.5)
        val retailerUserTester = retailerUserTesterFactory.create(country = CAN, currency = CAD)

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val red = product.options[0]
        val green = product.options[2]

        val itemWithRedColor = AddToCartItem(
            productOptionToken = red.token.id,
            quantity = 3,
        )
        val itemWithGreenColor = AddToCartItem(
            productOptionToken = green.token.id,
            quantity = 6,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemWithRedColor, itemWithGreenColor),
            ),
        )

        assertThat(red.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))
        assertThat(green.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(202_50L, "CAD")) // 22_50L * 3 + 22_50L * 6
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemWithRedColor,
                    totalItemPrice = FaireMoney(67_50L, "CAD"), // 22_50L * 3
                ),
                AddToCartItemPrice(
                    addToCartItem = itemWithGreenColor,
                    totalItemPrice = FaireMoney(135_00L, "CAD"), // 22_50L * 6
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for multiple items`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()
        val product11 = productBuilderProvider.get()
            .addProductOptionVariant("color", "red") {
                wholesalePriceCents(111_11L)
                retailPriceCents(222_22L)
            }
            .addProductOptionVariant("color", "blue") {
                wholesalePriceCents(112_22L)
                retailPriceCents(224_44L)
            }
            .build(brand1)
        val productOption11Red = product11.options.single { it.name == "red" }
        val productOption11Blue = product11.options.single { it.name == "blue" }

        val product12 = productBuilderProvider.get()
            .addProductOptionVariant("default", "green") {
                wholesalePriceCents(121_33L)
                retailPriceCents(242_66L)
            }
            .build(brand1)
        val productOption12GreenDefault = product12.options.single()

        val brand2 = brandBuilderProvider.get().build()
        val product21 = productBuilderProvider.get()
            .setPricesByWholesale(211_44L)
            .build(brand2)
        val productOption21Default = product21.options.single()

        val productOption11RedItem = AddToCartItem(
            productOptionToken = productOption11Red.token.id,
            quantity = 1,
        )
        val productOption11BlueItem = AddToCartItem(
            productOptionToken = productOption11Blue.token.id,
            quantity = 2,
        )
        val productOption12GreenDefaultItem = AddToCartItem(
            productOptionToken = productOption12GreenDefault.token.id,
            quantity = 3,
        )
        val productOption21DefaultItem = AddToCartItem(
            productOptionToken = productOption21Default.token.id,
            quantity = 4,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(
                    productOption11RedItem,
                    productOption11BlueItem,
                    productOption12GreenDefaultItem,
                    productOption21DefaultItem,
                ),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(1545_30L, "USD")) // 1 * 111_11 + 2 * 112_22 + 3 * 121_33 + 4 * 211_44
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = productOption11RedItem,
                    totalItemPrice = FaireMoney(111_11L, "USD"), // 1 * 111_11
                ),
                AddToCartItemPrice(
                    addToCartItem = productOption11BlueItem,
                    totalItemPrice = FaireMoney(224_44L, "USD"), // 2 * 112_22
                ),
                AddToCartItemPrice(
                    addToCartItem = productOption12GreenDefaultItem,
                    totalItemPrice = FaireMoney(363_99L, "USD"), // 3 * 121_33
                ),
                AddToCartItemPrice(
                    addToCartItem = productOption21DefaultItem,
                    totalItemPrice = FaireMoney(845_76L, "USD"), // 4 * 211_44
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for prepack and option items`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand1 = brandBuilderProvider.get().build()

        val product1 = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .addProductOptionVariant("size", "L")
            .build(brand1)

        val prepack11 = prePackProductBuilderProvider.get()
            .fromProduct(product1)
            .setPackName("Pack A: S–L")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 1))
            .build(brand1)

        val product2 = productBuilderProvider.get().build(brand1)
        val productOption22 = product2.options.first()

        val prepackItem = AddToCartItem(
            productCollectionToken = prepack11.token.id,
            quantity = 2,
        )
        val productOption22Item = AddToCartItem(
            productOptionToken = productOption22.token.id,
            quantity = 7,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(prepackItem, productOption22Item),
            ),
        )

        val expectedPrepackAddToCartItems = prepack11.productCollectionEvent.prepackItems.map { productOptionItem ->
            AddToCartItemPrice(
                addToCartItem = AddToCartItem(
                    productOptionToken = productOptionItem.productOptionToken.id,
                    productCollectionToken = prepack11.token.id,
                    quantity = productOptionItem.quantity * 2, // prepack11 is a pack of 2
                ),
                totalItemPrice = FaireMoney(productOptionItem.quantity * 2 * 20_00L, "USD"), // total quantity * 20_00L
            )
        }

        val expectedAddToCartItemPrices = listOf(
            AddToCartItemPrice(
                addToCartItem = productOption22Item,
                totalItemPrice = FaireMoney(140_00L, "USD"), // 7 * 20_00
            ),
        ) + expectedPrepackAddToCartItems

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(300_00L, "USD")) // 2 * 4 * 20_00 + 7 * 20_00
            assertThat(addToCartItemPrices).containsExactlyInAnyOrderElementsOf(expectedAddToCartItemPrices)
        }
    }

    @Test
    fun `compute expected add to cart amount with tester items`() {
        conversionRateRetriever.configureRate(USD, CAD, 1.5)

        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setTesterPriceCents(2_00L)
            .build(brand)
        val productOption = product.options.first()

        assertThat(productOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(20_00L, "USD"))
        assertThat(product.unitMultiplier).isEqualTo(6)

        val itemToCompute = AddToCartItem(
            productOptionToken = productOption.token.id,
            quantity = product.unitMultiplier,
            includesTester = true,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(122_00L, "USD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(122_00L, "USD"), // 20_00L * 6 + 2_00L
                ),
            )
        }

        val canRetailerUserTester = retailerUserTesterFactory.create(country = CAN, currency = CAD)

        val computeExpectedAddToCartAmountResponseCanRetailer = canRetailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponseCanRetailer) {
            assertThat(totalAmount).isEqualTo(FaireMoney(183_00L, "CAD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(183_00L, "CAD"), // 30_00L * 6 + 3_00L
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for product option without testers`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = productOption.token.id,
            quantity = product.unitMultiplier,
            includesTester = true,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(120_00L, "USD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(120_00L, "USD"),
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for a customized item`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 12L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .addProductCustomization(customization)
            .build(brand)

        val productCustomization = product.customizations.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = product.options.single().token.id,
            quantity = 12,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization.token.id,
                    type = productCustomization.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(240_00L, "USD"))
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(240_00L, "USD"),
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for customization which has price in USD, but converted to retailer's currency`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        conversionRateRetriever.configureRate(USD, GBP, 0.8)
        conversionRateRetriever.configureRate(EUR, GBP, 1.5)

        val ukRetailerUserTester = retailerUserTesterFactory.create(country = Country.GBR)
        val customization = ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(1_00L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setCurrency(EUR)
            .build()

        val productWithoutGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00L),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val productCustomization = productWithoutGbpPrice.customizations.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = productWithoutGbpPrice.options.single().token.id,
            quantity = 12,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization.token.id,
                    type = productCustomization.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )
        val computeExpectedAddToCartAmountResponse = ukRetailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(189_00L, "GBP")) // 15_75L * 12
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(189_00L, "GBP"), // original price in EUR: 10_00L EUR + 1_00L USD = 10_50L EUR = 15_75L GBP, then 15_75L * 12
                ),
            )
        }

        val productWithGbpPrice = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 15_00L),
                    buildUkPrice(wholesalePriceMinor = 10_00L),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val productCustomization2 = productWithGbpPrice.customizations.first()
        val itemToCompute2 = AddToCartItem(
            productOptionToken = productWithGbpPrice.options.single().token.id,
            quantity = 12,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization2.token.id,
                    type = productCustomization2.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )

        val computeExpectedAddToCartAmountResponse2 = ukRetailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute2),
            ),
        )

        with(computeExpectedAddToCartAmountResponse2) {
            assertThat(totalAmount).isEqualTo(FaireMoney(129_60L, "GBP")) // 10_80L * 12
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute2,
                    totalItemPrice = FaireMoney(129_60L, "GBP"), // original price in GBP: 10_00L GBP + 1_00L USD = 10_80L GBP, then 10_80L * 12
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for non-USD customization is returned with retailer's currency`() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        conversionRateRetriever.configureRate(USD, GBP, 0.8)
        conversionRateRetriever.configureRate(EUR, GBP, 1.5)

        val gbrCustomizationCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GBR_GEOCONSTRAINT,
            additionalCharge = moneyOf(20_00L, GBP),
        )
        val eurCustomizationCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = EU_GEOCONSTRAINT,
            additionalCharge = moneyOf(50_00L, EUR),
        )

        val ukRetailerUserTester = retailerUserTesterFactory.create(Country.GBR, currency = GBP)

        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
            additionalCharges = listOf(eurCustomizationCharge),
        )

        val fraBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setCurrency(EUR)
            .build()
        val productWithoutGbpCustomization = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00),
                    buildUkPrice(wholesalePriceMinor = 10_00),
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(fraBrand)

        val productCustomization = productWithoutGbpCustomization.customizations.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = productWithoutGbpCustomization.options.single().token.id,
            quantity = 10,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization.token.id,
                    type = productCustomization.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )
        val computeExpectedAddToCartAmountResponse = ukRetailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(850_00L, "GBP")) // 85_00L * 10
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(850_00L, "GBP"), // original price in GBP: 10_00L GBP + 50_00 EUR = 85_00L GBP, then 85_00L * 10
                ),
            )
        }

        val productWithGbpCustomization = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 10_00L),
                    buildUkPrice(wholesalePriceMinor = 10_00L),
                ),
            )
            .addProductCustomization(customization.copy(additionalCharges = listOf(gbrCustomizationCharge)))
            .setUnitMultiplier(1)
            .build(fraBrand)

        val productCustomization2 = productWithGbpCustomization.customizations.first()

        val itemToCompute2 = AddToCartItem(
            productOptionToken = productWithGbpCustomization.options.single().token.id,
            quantity = 10,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization2.token.id,
                    type = productCustomization2.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )
        val computeExpectedAddToCartAmountResponse2 = ukRetailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute2),
            ),
        )

        with(computeExpectedAddToCartAmountResponse2) {
            assertThat(totalAmount).isEqualTo(FaireMoney(300_00L, "GBP")) // 30_00L * 10
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute2,
                    totalItemPrice = FaireMoney(300_00L, "GBP"), // original price in GBP: 10_00L GBP + 20_00 GBP = 30_00L GBP, then 30_00L * 10
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for product customization should be in retailer currency on cart for CAN`() {
        conversionRateRetriever.configureRate(CAD, USD, 2.00)
        val retailerUserTester = retailerUserTesterFactory.create(country = CAN)
        assertThat(eventBus.takeEvents<RetailerEvent>().last().currency.toCurrencyUnit()).isEqualTo(USD)

        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOptionVariant("color", "red")
            .addProductCustomization(defaultProductCustomization())
            .build(brand)

        val productCustomization = product.customizations.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = product.options.single().token.id,
            quantity = 8,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization.token.id,
                    type = productCustomization.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )

        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(196_00L, "USD")) // 24_50L * 8
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(196_00L, "USD"), // 20_00L USD + 4_50 USD, then 24_50L * 8
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `compute expected add to cart amount for multiple item options with a zero quantity option`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)
        val redOption = product.options[0]
        val greenOption = product.options[2]

        val itemWithRedColor = AddToCartItem(
            productOptionToken = redOption.token.id,
            quantity = 0,
        )
        val itemWithGreenColor = AddToCartItem(
            productOptionToken = greenOption.token.id,
            quantity = 6,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemWithRedColor, itemWithGreenColor),
            ),
        )

        assertThat(redOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))
        assertThat(greenOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(90_00L, "USD")) // 15_00L * 0 + 15_00L * 6
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemWithRedColor,
                    totalItemPrice = FaireMoney(0L, "USD"), // 15_00L * 0
                ),
                AddToCartItemPrice(
                    addToCartItem = itemWithGreenColor,
                    totalItemPrice = FaireMoney(90_00L, "USD"), // 15_00L * 6
                ),
            )
        }
    }

    @Test
    fun `compute expected add to cart amount for product with no additional charge customization`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductCustomization(ProductCustomization(required = true))
            .build(brand)

        val productCustomization = product.customizations.first()

        val itemToCompute = AddToCartItem(
            productOptionToken = product.options.single().token.id,
            quantity = 5,
            includesTester = false,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = productCustomization.token.id,
                    type = productCustomization.type,
                    value_ = "Jimmy Johnny",
                ),
            ),
        )

        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(100_00L, "USD")) // 20_00L * 5
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(100_00L, "USD"),
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `compute expected add to cart amount for a single item with product promo discount`() {
        val brand = brandBuilderProvider.get().build()
        val retailerUserTester = retailerUserTesterFactory.create()
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.first()

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 10_00L,
        )

        val itemToCompute = AddToCartItem(
            productOptionToken = productOption.token.id,
            quantity = product.unitMultiplier,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemToCompute),
            ),
        )

        assertThat(productOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(20_00L, "USD"))
        assertThat(product.unitMultiplier).isEqualTo(6)

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(108_00L, "USD")) // 20_00L * 6 - 12_00L (10% promo discount)
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemToCompute,
                    totalItemPrice = FaireMoney(108_00L, "USD"),
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `compute expected add to cart amount for multiple item options with product promo discount`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(200_00L)
            .build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(15_00L)
            .setUnitMultiplier(3L)
            .addProductOptionVariant("color", "red")
            .addProductOptionVariant("color", "blue")
            .addProductOptionVariant("color", "green")
            .build(brand)

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 10_00L,
        )

        val redOption = product.options[0]
        val greenOption = product.options[2]

        val itemWithRedColor = AddToCartItem(
            productOptionToken = redOption.token.id,
            quantity = 3,
        )
        val itemWithGreenColor = AddToCartItem(
            productOptionToken = greenOption.token.id,
            quantity = 6,
        )
        val computeExpectedAddToCartAmountResponse = retailerUserTester.computeExpectedAddToCartAmount(
            request = ComputeExpectedAddToCartAmountRequest(
                addToCartItems = listOf(itemWithRedColor, itemWithGreenColor),
            ),
        )

        assertThat(redOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))
        assertThat(greenOption.prices.first().wholesalePrice).isEqualTo(FaireMoney(15_00L, "USD"))

        with(computeExpectedAddToCartAmountResponse) {
            assertThat(totalAmount).isEqualTo(FaireMoney(121_50L, "USD")) // 15_00L * 3 + 15_00L * 6 - 10% off = 135_00L - 13_50L
            assertThat(addToCartItemPrices).containsExactly(
                AddToCartItemPrice(
                    addToCartItem = itemWithRedColor,
                    totalItemPrice = FaireMoney(40_50L, "USD"), // 15_00L * 3 - 10% off = 40_50L
                ),
                AddToCartItemPrice(
                    addToCartItem = itemWithGreenColor,
                    totalItemPrice = FaireMoney(81_00L, "USD"), // 15_00L * 6 - 10% off = 81_00L
                ),
            )
        }
    }

    private fun defaultProductCustomization(): ProductCustomization {
        return ProductCustomization(
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(4_50L, USD),
                ),
            ),
            instructions = "Name here",
            minOrderQuantity = 12L,
            required = false,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )
    }

    private fun buildEuropePrice(wholesalePriceMinor: Long, retailPriceMinor: Long? = null): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = EU_GEOCONSTRAINT,
            wholesalePrice = moneyOf(wholesalePriceMinor, EUR),
            retailPrice = moneyOf(retailPriceMinor ?: (wholesalePriceMinor * 2), EUR),
        )
    }

    private fun buildUkPrice(wholesalePriceMinor: Long, retailPriceMinor: Long? = null): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GBR_GEOCONSTRAINT,
            wholesalePrice = moneyOf(wholesalePriceMinor, GBP),
            retailPrice = moneyOf(retailPriceMinor ?: (wholesalePriceMinor * 2), GBP),
        )
    }
}
