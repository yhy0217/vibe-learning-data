package com.faire.catalogs.products

import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.hasDebugMessageContaining
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.getOption
import com.faire.product.setTesterPrice
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.iso3166.ISO3166Alpha3
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.tuple
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiProductTesterTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `add product option within product without tester should not have tester price cents`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "Green")
            .setTesterPrice(moneyOf(700L, USD))
            .build(brand)

        val newOption = ProductOption(
            variations = listOf(ProductVariation("Color", "Black")),
            hasTesters = false,
            wholesalePriceCents = product.options.single().findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents,
            retailPriceCents = product.options.single().findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents,
        )

        val newOptions = product.options + newOption

        val newMap = product.variationMap!!.copy(
            entries = product.variationMap!!.entries.map { it.copy(values = it.values + "Black") },
        )

        val updatedProduct = brandUser.updateProduct(
            product.copy(options = newOptions, variationMap = newMap),
        ).product!!

        assertThat(updatedProduct.options).hasSize(2)
        with(updatedProduct.getOption("Black")) {
            assertThat(hasTesters).isFalse()
            assertThat(testerPriceCents).isNull()
            assertThat(testerPrice).isNull()
        }
    }

    @Test
    fun `update product option within product without tester should not have tester price cents`() {
        val product = productBuilderProvider.get()
            .setTesterPrice(moneyOf(500L, USD))
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Large")
            .build(brand)

        val productOption = product.getOption("Small")
        with(productOption) {
            assertThat(hasTesters).isTrue()
            assertThat(testerPriceCents).isEqualTo(5_00L)
            assertThat(testerPrice).isEqualToUSD(5_00L)
        }

        val updatedProduct = product.copy(
            options = product.options.map { option ->
                if (option.token == productOption.token) {
                    option.copy(hasTesters = false)
                } else {
                    option
                }
            },
        )
        val response = brandUser.updateProduct(updatedProduct)

        with(response.product!!.getOption("Small")) {
            assertThat(hasTesters).isFalse()
            assertThat(testerPriceCents).isNull()
            assertThat(testerPrice).isNull()
        }
    }

    @Test
    fun `deleted product option with tester does not block product update`() {
        val product = productBuilderProvider.get()
            .setTesterPrice(moneyOf(5_00L, USD))
            .addProductOptionVariant("Size", "S")
            .addProductOptionVariant("Size", "M")
            .build(brand)

        // soft delete an option
        val optionToDelete = product.options.firstOrNull { it.variations.single().value_ == "S" }!!
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    optionToDelete.copy(lifecycleState = SOFT_DELETED),
                ),
            ),
        ).product!!

        // delete tester price
        val optionToDeleteTester = product.options.firstOrNull { it.variations.single().value_ == "M" }!!
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    optionToDeleteTester.copy(hasTesters = false),
                ),
                testerPrices = listOf(),
            ),
        ).product!!

        val brandProductUpdate = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.testerPrices).isEmpty()

            val dbProductOptions = dbProduct.optionsIncludingDeleted
            val dbDeletedOption = dbProductOptions.firstOrNull { it.token.id == optionToDelete.token!! }!!
            assertThat(dbDeletedOption.hasTesters).isTrue()
            assertThat(dbDeletedOption.states.isDeleted).isTrue()

            val dbOptionWithoutTester = dbProductOptions.firstOrNull { it.token.id == optionToDeleteTester.token!! }!!
            assertThat(dbOptionWithoutTester.hasTesters).isFalse()

            wireAdapter.toWire(dbProduct).toBrandProductUpdate()
        }

        // Update does not fail on missing testerPrices validation
        brandUser.updateProduct(brandProductUpdate)
    }

    @Test
    fun `product with tester price will double write international tester price to db`() {
        val testerPrice = 10_00L
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        hasTesters = true,
                    ),
                ),
            )
            .setTesterPrice(moneyOf(testerPrice, USD))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            assertThat(dbProduct.testerPriceCents).isEqualTo(testerPrice)
            with(dbProduct.testerPrices.single()) {
                assertThat(currency).isEqualTo(USD)
                assertThat(amountMinor).isEqualTo(testerPrice)
            }
        }

        // With the legacy price field
        val productWithPriceCents = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        hasTesters = true,
                    ),
                ),
            )
            .setTesterPrice(moneyOf(testerPrice, USD))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProductWithPriceCents = ProductQueries.findByToken(session, productWithPriceCents.token!!)

            assertThat(dbProductWithPriceCents.testerPriceCents).isEqualTo(testerPrice)
            with(dbProductWithPriceCents.testerPrices.single()) {
                assertThat(currency).isEqualTo(USD)
                assertThat(amountMinor).isEqualTo(testerPrice)
            }
        }
    }

    @Test
    fun `product without tester price will not create product tester price in db`() {
        val productWithoutTester = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        hasTesters = false,
                    ),
                ),
            )
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProductWithoutTester = ProductQueries.findByToken(session, productWithoutTester.token!!)
            assertThat(dbProductWithoutTester.testerPriceCents).isNull()
            assertThat(dbProductWithoutTester.testerPrices).isEmpty()
        }
    }

    @Test
    fun `create product with non-USD testers`() {
        val testerPrice = 10_00L
        val draftProduct = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)

        val testerPrices = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(testerPrice, USD)),
            ProductTesterPrice(CAN_GEOCONSTRAINT, moneyOf(testerPrice + 50L, CAD)),
        )

        val productWithTesterPrices = brandUser.createProduct(
            draftProduct.copy(
                testerPrices = testerPrices,
                options = draftProduct.options.map { it.copy(hasTesters = true) },
            ),
        ).product!!

        assertThat(productWithTesterPrices.lifecycleState).isNotEqualTo(DRAFT)

        // Ensure that USD value was used for price and priceCents
        assertThat(productWithTesterPrices.testerPriceCents).isEqualTo(testerPrice)
        assertThat(productWithTesterPrices.testerPrice).isEqualTo(moneyOf(testerPrice, USD))

        // Ensure that both currencies were returned
        assertThat(productWithTesterPrices.testerPrices).containsExactlyInAnyOrderElementsOf(testerPrices)
    }

    @Test
    fun `add non-USD testers to existing product`() {
        val testerPrice = 10_00L
        val defaultProduct = productBuilderProvider.get()
            .build(brand)

        val testerPrices = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(testerPrice, USD)),
            ProductTesterPrice(CAN_GEOCONSTRAINT, moneyOf(testerPrice + 50L, CAD)),
        )

        val productWithTesterPrices = brandUser.updateProduct(
            defaultProduct.copy(
                testerPrices = testerPrices,
                options = defaultProduct.options.map { it.copy(hasTesters = true) },
            ),
        ).product!!

        assertThat(productWithTesterPrices.testerPriceCents).isEqualTo(testerPrice)
        assertThat(productWithTesterPrices.testerPrice).isEqualTo(moneyOf(testerPrice, USD))
        assertThat(productWithTesterPrices.testerPrices).containsExactlyInAnyOrderElementsOf(testerPrices)
    }

    @Test
    fun `update non-USD testers to existing product with non-USD testers`() {
        val oldTesterPrice = 10_00L
        val defaultProduct = productBuilderProvider.get()
            .build(brand)

        val testerPrices = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(oldTesterPrice, USD)),
            ProductTesterPrice(CAN_GEOCONSTRAINT, moneyOf(oldTesterPrice + 50L, CAD)),
        )

        // Add tester prices to product
        val productWithTesterPrices = brandUser.updateProduct(
            defaultProduct.copy(
                testerPrices = testerPrices,
                options = defaultProduct.options.map { it.copy(hasTesters = true) },
            ),
        ).product!!

        // Updating tester prices
        // 1. Update tester price for USD value
        // 2. Remove CAD value
        // 3. Add new GBR value
        val newTesterPrice = 50_00L
        val newTesterPrices = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(newTesterPrice, USD)),
            ProductTesterPrice(GBR_GEOCONSTRAINT, moneyOf(newTesterPrice + 50L, GBP)),
        )

        val updatedProduct = brandUser.updateProduct(
            productWithTesterPrices.copy(testerPrices = newTesterPrices),
        ).product!!

        assertThat(updatedProduct.testerPriceCents).isEqualTo(newTesterPrice)
        assertThat(updatedProduct.testerPrice).isEqualTo(moneyOf(newTesterPrice, USD))
        assertThat(updatedProduct.testerPrices).containsExactlyInAnyOrderElementsOf(newTesterPrices)

        // Ensure that the CAD charge was soft deleted
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, updatedProduct.token!!)

            assertThat(dbProduct.allTesterPrices)
                .extracting("currency", "amountMinor", "deleted")
                .contains(
                    tuple(CAD, oldTesterPrice + 50L, true),
                )
        }
    }

    @Test
    fun `update price of a soft deleted international tester price un-deletes it`() {
        val testerPrice = 10_00L
        val defaultProduct = productBuilderProvider.get()
            .build(brand)

        val testerPrices = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(testerPrice, USD)),
            ProductTesterPrice(CAN_GEOCONSTRAINT, moneyOf(testerPrice + 50L, CAD)),
        )

        // Add tester prices to product
        val productWithTesterPrices = brandUser.updateProduct(
            defaultProduct.copy(
                testerPrices = testerPrices,
                options = defaultProduct.options.map { it.copy(hasTesters = true) },
            ),
        ).product!!

        // Delete CAD tester price
        val testerPricesWithoutCad = listOf(
            ProductTesterPrice(USA_GEOCONSTRAINT, moneyOf(testerPrice, USD)),
        )

        val productWithDeletedCadTesterPrice = brandUser.updateProduct(
            productWithTesterPrices.copy(testerPrices = testerPricesWithoutCad),
        ).product!!

        // Ensure that CAD tester price is gone
        assertThat(productWithDeletedCadTesterPrice.testerPrices)
            .containsExactlyInAnyOrderElementsOf(testerPricesWithoutCad)

        // Bring back CAD tester price
        val productWithCadTesterPrice = brandUser.updateProduct(
            productWithTesterPrices.copy(testerPrices = testerPrices),
        ).product!!

        // Ensure that there is no duplicate CAD tester
        assertThat(productWithCadTesterPrice.testerPrices)
            .containsExactlyInAnyOrderElementsOf(testerPrices)

        // Ensure that there is no duplicate in DB
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productWithDeletedCadTesterPrice.token!!)

            assertThat(dbProduct.allTesterPrices)
                .extracting("currency", "amountMinor", "deleted")
                .containsExactlyInAnyOrder(
                    tuple(CAD, testerPrice + 50L, false),
                    tuple(USD, testerPrice, false),
                )
        }
    }

    @Test
    fun `validates non-USD testers`() {
        val testerPrice = 10_00L
        val draftProduct = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)

        val testerPricesWithoutGeoConstraint = listOf(
            ProductTesterPrice(
                testerPrice = moneyOf(testerPrice, USD),
            ),
        )
        assertThatThrownBy {
            brandUser.createProduct(
                draftProduct.copy(
                    testerPrices = testerPricesWithoutGeoConstraint,
                    options = draftProduct.options.map { it.copy(hasTesters = true) },
                ),
            ).product!!
        }.isBadRequest("geoConstraint cannot be null")

        val testerPricesWithoutTesterPrice = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
            ),
        )
        assertThatThrownBy {
            brandUser.createProduct(
                draftProduct.copy(
                    testerPrices = testerPricesWithoutTesterPrice,
                    options = draftProduct.options.map { it.copy(hasTesters = true) },
                ),
            ).product!!
        }.isBadRequest("testerPrice cannot be null")

        val testerPricesWithoutAmountCents = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = FaireMoney(currency = "USD"),
            ),
        )
        assertThatThrownBy {
            brandUser.createProduct(
                draftProduct.copy(
                    testerPrices = testerPricesWithoutAmountCents,
                    options = draftProduct.options.map { it.copy(hasTesters = true) },
                ),
            ).product!!
        }.isServiceException(ProductValidationException.Type.TESTER_PRICE_AMOUNT_MISSING)

        val testerPricesWithoutCurrency = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = FaireMoney(amountCents = testerPrice),
            ),
        )
        assertThatThrownBy {
            brandUser.createProduct(
                draftProduct.copy(
                    testerPrices = testerPricesWithoutCurrency,
                    options = draftProduct.options.map { it.copy(hasTesters = true) },
                ),
            ).product!!
        }.isBadRequest("testerPrice.currency cannot be null")

        val testerPricesWithDuplicateCurrency = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = moneyOf(testerPrice, USD),
            ),
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = moneyOf(testerPrice, USD),
            ),
        )

        val expectedMessage = "Duplicate tester prices for currency USD"
        assertThatThrownBy {
            brandUser.createProduct(
                draftProduct.copy(
                    testerPrices = testerPricesWithDuplicateCurrency,
                    options = draftProduct.options.map { it.copy(hasTesters = true) },
                ),
            ).product!!
        }.isServiceException(ProductValidationException.Type.DUPLICATE_CURRENCY_FOR_TESTER_PRICE)
            .hasLocalizedMessageContaining(expectedMessage)
            .hasDebugMessageContaining(expectedMessage)
    }

    @Test
    fun `creating a product with non-USD Setting can have null testerPriceCents`() {
        val testerPrice = 10_00L
        val defaultProduct = productBuilderProvider.get()
            .build(brand)

        val testerPrices = listOf(
            ProductTesterPrice(GBR_GEOCONSTRAINT, moneyOf(testerPrice, GBP)),
            ProductTesterPrice(CAN_GEOCONSTRAINT, moneyOf(testerPrice + 50L, CAD)),
        )

        val productWithTesterPrices = brandUser.updateProduct(
            defaultProduct.copy(
                testerPrices = testerPrices,
                options = defaultProduct.options.map { it.copy(hasTesters = true) },
            ),
        ).product!!

        assertThat(productWithTesterPrices.testerPriceCents).isNull()
        assertThat(productWithTesterPrices.testerPrices).containsExactlyInAnyOrderElementsOf(testerPrices)
    }
}
