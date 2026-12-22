package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.preorder.task.ProductExpectedShipDateExpirationTask
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.assertLifecycleState
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.getOption
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.tasks.TestTaskRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val NOON_UTC = DateTime(2020, 1, 1, 12, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductLifecycleStateTest {
    @MiskTestModule
    private val module = Modules.override(
        Modules.combine(
            TestCatalogsAppModule,
            TestCoreWireCacheModule,
        ),
    ).with(TestImmediatelyConsistentFollowerReadModule)

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `creating a product via ProductBuilder defaults lifecycle state to PUBLISHED`() {
        val product = productBuilderProvider.get().build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            dbProduct.getNonDeletedOptions().forEach { option ->
                assertThat(option.states.state).isEqualTo(Product.State.FOR_SALE)
                assertThat(option.states.lifecycleState).isEqualTo(PUBLISHED)
            }
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(PUBLISHED)
        }
    }

    // TODO (Raf): this assertion should change to DRAFT in the future
    @Test
    fun `creating a product via api defaults lifecycle state to UNPUBLISHED`() {
        // no active, deleted, state, lifecycleState, or saleState
        val productToCreate = Product(
            brandToken = brand.token.id,
            options = listOf(
                ProductOption(
                    retailPriceCents = 100_00L,
                    wholesalePriceCents = 50_00L,
                ),
            ),
            variationMap = ProductVariationMap(listOf()),
            name = "Test Product",
            images = listOf(Image(url = "https://www.bluntusa.com/metro1.jpg")),
            unitMultiplier = 5L,
        )

        val product = brandUser.createProduct(productToCreate).product!!

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            dbProduct.getNonDeletedOptions().forEach { option ->
                assertThat(option.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
                assertThat(option.states.lifecycleState).isEqualTo(UNPUBLISHED)
            }
            assertThat(dbProduct.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(UNPUBLISHED)
        }
    }

    @Test
    fun `deleting a product sets lifecycle state to SOFT_DELETED`() {
        val product = productBuilderProvider.get().build(brand)
        brandUser.deleteProduct(product.token!!)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
        }
    }

    @Test
    fun `cannot create a product in DRAFT lifecycle state without a name`() {
        val productToCreate = Product(
            brandToken = brand.token.id,
            state = Product.State.NOT_FOR_SALE,
            variationMap = ProductVariationMap(listOf()),
            options = listOf(),
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        assertThatThrownBy {
            brandUser.createProduct(productToCreate)
        }.isServiceException(ProductValidationException.Type.NAME_IS_MISSING)
            .hasLocalizedMessageContaining("Product name is missing")
    }

    @Test
    fun `cannot create a product in DRAFT lifecycle state with invalid variations`() {
        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
            variationMap = ProductVariationMap(
                listOf(ProductVariationMap.Entry(name = "colour", values = listOf("red", "blue"))),
            ),
            options = listOf(
                ProductOption(variations = listOf(ProductVariation("colour", "green"))),
            ),
        )

        assertThatThrownBy {
            brandUser.createProduct(productToCreate)
        }.isBadRequest() // "green" not a valid variation value
    }

    @Test
    fun `can create a product in DRAFT lifecycle state and skip field validation`() {
        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(variations = listOf()),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        val product = brandUser.createProduct(productToCreate).product!!
        with(product) {
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(images).isNullOrEmpty()
            assertThat(unitMultiplier).isEqualTo(0)
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(options.single().name).isEqualTo("default")
            assertThat(options.single().wholesalePrice!!.amountCents).isEqualTo(0L)
            assertThat(options.single().retailPrice!!.amountCents).isEqualTo(0L)
        }
    }

    @Test
    fun `can update a DRAFT product and skip field validation`() {
        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(variations = listOf()),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        val product = brandUser.createProduct(productToCreate).product!!

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                state = Product.State.NOT_FOR_SALE,
                lifecycleState = Product.LifecycleState.DRAFT,
                unitMultiplier = 3,
                minOrderQuantity = 2,
                options = listOf(
                    product.options.single()
                        .addOrUpdatePrice(
                            buildUsaPrice(
                                wholesalePriceMinor = 4L,
                                retailPriceMinor = 0L,
                            ),
                        ),
                ),
            ),
        ).product!!
        with(updatedProduct) {
            assertThat(lifecycleState)
                .isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(images).isNullOrEmpty()
            assertThat(unitMultiplier).isEqualTo(3)
            assertThat(minOrderQuantity).isEqualTo(2)
            assertThat(options.single().name).isEqualTo("default")
            assertThat(options.single().wholesalePrice!!.amountCents).isEqualTo(4L)
            assertThat(options.single().retailPrice!!.amountCents).isEqualTo(0L)
        }
    }

    @Test
    fun `create a product in DRAFT lifecycle with only shopCurrency other than USD specified`() {
        val frenchBrand = brandBuilderProvider.get()
            .setBasedIn(Country.FRA)
            .setShopCurrency(CurrencyUnit.EUR)
            .build()
        val frenchBrandUser = brandUserTesterFactory.signUp(frenchBrand, localeKey = LocaleKey.FRENCH)

        val retailPrice = moneyOf(4, CurrencyUnit.EUR)
        val wholeSalePrice = moneyOf(2, CurrencyUnit.EUR)

        val productToCreate = Product(
            brandToken = frenchBrand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(
                    variations = listOf(),
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                            retailPrice = retailPrice,
                            wholesalePrice = wholeSalePrice,
                        ),
                    ),
                ),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
            wholesalePriceCents = null,
            retailPriceCents = null,
        )

        val product = frenchBrandUser.createProduct(productToCreate).product!!
        with(product) {
            assertThat(lifecycleState)
                .isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(images).isNullOrEmpty()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(options.single().prices).hasSize(1)
            assertThat(options.single().prices.single().retailPrice).isEqualTo(retailPrice)
            assertThat(options.single().prices.single().wholesalePrice).isEqualTo(wholeSalePrice)
        }
    }

    @Test
    fun `create a product in DRAFT lifecycle with no currency value specified, with European brand`() {
        val frenchBrand = brandBuilderProvider.get().setShopCurrency(CurrencyUnit.EUR).build()
        val frenchBrandUser = brandUserTesterFactory.signUp(frenchBrand, LocaleKey.FRENCH)

        val productToCreate = Product(
            brandToken = frenchBrand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(variations = listOf(), prices = listOf()),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
            wholesalePriceCents = null,
            retailPriceCents = null,
        )
        val product = frenchBrandUser.createProduct(productToCreate).product!!

        val expectedDefaultPrice = moneyOf(0, CurrencyUnit.EUR)
        with(product) {
            assertThat(lifecycleState)
                .isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(images).isNullOrEmpty()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(options.single().prices).hasSize(1)
            assertThat(options.single().prices.single().retailPrice).isEqualTo(expectedDefaultPrice)
            assertThat(options.single().prices.single().wholesalePrice).isEqualTo(expectedDefaultPrice)
        }
    }

    @Test
    fun `create a product in DRAFT lifecycle with USD currency value specified, with European brand`() {
        val frenchBrand = brandBuilderProvider.get().setShopCurrency(CurrencyUnit.EUR).build()
        val frenchBrandUser = brandUserTesterFactory.signUp(frenchBrand, LocaleKey.FRENCH)
        val retailPrice = moneyOf(4, CurrencyUnit.USD)
        val wholeSalePrice = moneyOf(2, CurrencyUnit.USD)

        val productToCreate = Product(
            brandToken = frenchBrand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(
                    variations = listOf(),
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                            retailPrice = retailPrice,
                            wholesalePrice = wholeSalePrice,
                        ),
                    ),
                ),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
            wholesalePriceCents = null,
            retailPriceCents = null,
        )
        val product = frenchBrandUser.createProduct(productToCreate).product!!

        with(product) {
            assertThat(lifecycleState)
                .isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(images).isNullOrEmpty()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(options.single().prices).hasSize(1)
            assertThat(options.single().prices.single().retailPrice).isEqualTo(retailPrice)
            assertThat(options.single().prices.single().wholesalePrice).isEqualTo(wholeSalePrice)
        }
    }

    @Test
    fun `can delete a DRAFT product and skip field validation`() {
        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(variations = listOf()),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        val product = brandUser.createProduct(productToCreate).product!!
        brandUser.deleteProduct(product.token!!)
        assertThat(brandUser.allProducts.single().lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `cannot make a product NOT_FOR_SALE + PUBLISHED`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()

        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            unitMultiplier = 3,
            minOrderQuantity = 0,
            options = listOf(
                ProductOption(
                    variations = listOf(),
                    wholesalePriceCents = 4L,
                    retailPriceCents = 8L,
                ),
            ),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        var product = brandUser.createProduct(productToCreate).product!!
        assertThat(product.state).isEqualTo(Product.State.NOT_FOR_SALE)
        assertThat(product.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)

        val update = product.withoutLegacyStateFields()
            .copy(
                state = null,
                lifecycleState = PUBLISHED,
                options = product.options.map { it.copy(lifecycleState = UNPUBLISHED) },
                taxonomyType = serviceEventFixture.fakeTaxonomyType(),
            )

        product = brandUser.updateProduct(update).product!!
        assertThat(product.state).isEqualTo(Product.State.FOR_SALE)
        assertThat(product.lifecycleState).isEqualTo(PUBLISHED)

        val update2 = product.withoutLegacyStateFields()
            .copy(
                state = null,
                lifecycleState = PUBLISHED,
            )

        product = brandUser.updateProduct(update2).product!!
        assertThat(product.state).isEqualTo(Product.State.FOR_SALE)
        assertThat(product.lifecycleState).isEqualTo(PUBLISHED)

        val update3 = product.withoutLegacyStateFields()
            .copy(
                state = null,
                lifecycleState = PUBLISHED,
                options = product.options.map { it.copy(lifecycleState = PUBLISHED) },
            )

        product = brandUser.updateProduct(update3).product!!
        product.assertLifecycleState(PUBLISHED)
        product.options.single().assertLifecycleState(PUBLISHED)

        val update4 = product.withoutLegacyStateFields()
            .copy(
                state = null,
                lifecycleState = PUBLISHED,
                options = product.options.map {
                    it.copy(state = Product.State.NOT_FOR_SALE, lifecycleState = UNPUBLISHED)
                },
            )

        product = brandUser.updateProduct(update4).product!!
        product.assertLifecycleState(PUBLISHED)
        product.options.single().assertLifecycleState(PUBLISHED)

        product = brandUser.updateProduct(update3).product!!
        product.assertLifecycleState(PUBLISHED)
        product.options.single().assertLifecycleState(PUBLISHED)
    }

    @Test
    fun `bulk update product lifecycle state and bulk delete`() {
        val adminUserTester = adminUserTesterFactory.create()
        val products = (1..4).map { productBuilderProvider.get().build(brand) }

        val disableResponse = adminUserTester.bulkUpdateProductLifecycleState(
            brand.token.id,
            products.map { it.token!! },
            UNPUBLISHED,
        )
        assertThat(disableResponse.productsUpdated).isEqualTo(4)
        assertThat(disableResponse.errors).isEmpty()

        val unpublishedProducts = adminUserTester.searchMakerProducts(
            brandToken = brand.token.id,
            includeInactive = true,
        ).products
        assertThat(unpublishedProducts).hasSize(4)
        assertThat(unpublishedProducts).allMatch { it.lifecycleState == UNPUBLISHED }

        val singleDeleteResponse = adminUserTester.bulkDeleteProducts(
            brand.token.id,
            listOf(products[0].token!!),
        )
        assertThat(singleDeleteResponse.productsUpdated).isEqualTo(1)
        assertThat(singleDeleteResponse.errors).isEmpty()

        val productsAfterSingleDelete = adminUserTester.searchMakerProducts(
            brandToken = brand.token.id,
            includeInactive = true,
        ).products
        assertThat(productsAfterSingleDelete).hasSize(3)
        assertThat(productsAfterSingleDelete).allMatch { it.lifecycleState == UNPUBLISHED }

        val enabledResponse = adminUserTester.bulkUpdateProductLifecycleState(
            brand.token.id,
            products.map { it.token!! },
            PUBLISHED,
        )
        with(enabledResponse) {
            assertThat(productsUpdated).isEqualTo(3)
            assertThat(errors).hasSize(1)
            assertThat(errors.entries.single().key).isEqualTo(products[0].token)
            assertThat(errors.entries.single().value).isEqualTo("Cannot make a SOFT_DELETED product PUBLISHED")
        }

        // After enable
        val productsAfterEnable = adminUserTester.searchMakerProducts(
            brandToken = brand.token.id,
            includeInactive = true,
        ).products
        assertThat(productsAfterEnable).hasSize(3)
        assertThat(productsAfterEnable).allMatch { it.lifecycleState == PUBLISHED }

        val deletedResponse = adminUserTester.bulkDeleteProducts(
            brand.token.id,
            products.map { it.token!! },
        )
        assertThat(deletedResponse.errors).isEmpty()
        assertThat(deletedResponse.productsUpdated).isEqualTo(4)

        val productsAfterDelete = adminUserTester.searchMakerProducts(
            brandToken = brand.token.id,
            includeInactive = true,
        ).products
        assertThat(productsAfterDelete).isEmpty()
    }

    @Test
    fun `bulk update product lifecycle state triggers validation`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val adminUserTester = adminUserTesterFactory.create()

        val productToCreate = Product(
            brandToken = brand.token.id,
            name = "Test Product",
            variationMap = ProductVariationMap(listOf()),
            options = listOf(
                ProductOption(
                    variations = listOf(),
                ),
            ),
            images = listOf(brandUser.uploadImage()),
            state = Product.State.NOT_FOR_SALE,
            lifecycleState = Product.LifecycleState.DRAFT,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )

        val product = brandUser.createProduct(productToCreate).product!!
        val productToken = product.token!!
        assertThat(product.state).isEqualTo(Product.State.NOT_FOR_SALE)
        assertThat(product.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)

        val publishResponse = adminUserTester.bulkUpdateProductLifecycleState(
            brand.token.id,
            listOf(productToken),
            PUBLISHED,
        )
        with(publishResponse) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("Case quantity needs to be positive")
        }

        val unpublishResponse = adminUserTester.bulkUpdateProductLifecycleState(
            brand.token.id,
            listOf(productToken),
            UNPUBLISHED,
        )
        with(unpublishResponse) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("Case quantity needs to be positive")
        }

        var updatedProduct = brandUser.updateProduct(
            product.withoutLegacySaleStateFields().copy(
                unitMultiplier = 1,
                minOrderQuantity = 1,
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
        ).product!!

        with(adminUserTester.bulkUpdateProductLifecycleState(brand.token.id, listOf(productToken), PUBLISHED)) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("USD wholesale price must be greater than zero.")
        }

        updatedProduct = brandUser.updateProduct(
            updatedProduct.withoutLegacySaleStateFields().copy(
                wholesalePriceCents = 0,
                retailPriceCents = 0,
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
        ).product!!

        with(adminUserTester.bulkUpdateProductLifecycleState(brand.token.id, listOf(productToken), PUBLISHED)) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("USD wholesale price must be greater than zero.")
        }

        updatedProduct = brandUser.updateProduct(
            updatedProduct.withoutLegacySaleStateFields().copy(
                wholesalePriceCents = 1,
                retailPriceCents = 2,
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
        ).product!!

        with(adminUserTester.bulkUpdateProductLifecycleState(brand.token.id, listOf(productToken), PUBLISHED)) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("USD wholesale price must be greater than zero.")
        }

        brandUser.updateProduct(
            updatedProduct.withoutLegacySaleStateFields().copy(
                unitMultiplier = 8,
                minOrderQuantity = 1,
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
        ).product!!

        with(adminUserTester.bulkUpdateProductLifecycleState(brand.token.id, listOf(productToken), PUBLISHED)) {
            assertThat(productsUpdated).isEqualTo(0)
            assertThat(errors.entries.single().key).isEqualTo(productToken)
            assertThat(errors.entries.single().value).isEqualTo("Product minimum order quantity must be a multiple of case size")
        }

        // no change
        assertThat(brandUser.allProducts.single().lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
    }

    @Test
    fun `bulk update product lifecycle state denies invalid requests`() {
        val adminUserTester = adminUserTesterFactory.create()
        val product = productBuilderProvider.get().build(brand)
        val secondBrand = brandBuilderProvider.get().build()
        val secondProduct = productBuilderProvider.get().build(secondBrand)

        assertThatThrownBy {
            adminUserTester.bulkUpdateProductLifecycleState(
                brandToken = brand.token.id,
                productTokens = listOf(),
                state = PUBLISHED,
            )
        }.isBadRequest("Must provide product tokens")

        assertThatThrownBy {
            adminUserTester.bulkUpdateProductLifecycleState(
                brandToken = brand.token.id,
                productTokens = listOf(product.token!!, secondProduct.token!!),
                state = Product.LifecycleState.SOFT_DELETED,
            )
        }.isBadRequest("Can not delete with this API. See /api/product/bulk-delete")

        assertThatThrownBy {
            adminUserTester.bulkUpdateProductLifecycleState(
                brandToken = brand.token.id,
                productTokens = listOf(product.token!!, secondProduct.token!!),
                state = null,
            )
        }.isBadRequest("Lifecycle State must be set")

        assertThatThrownBy {
            adminUserTester.bulkUpdateProductLifecycleState(
                brandToken = brand.token.id,
                productTokens = listOf(product.token!!, secondProduct.token!!),
                state = PUBLISHED,
            )
        }.isUnauthorized()
    }

    @Test
    fun `bulk update product lifecycle shows proper message when operation was not completed`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val product = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Color", "Red")),
                    lifecycleState = UNPUBLISHED,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("Color", "Blue")),
                    lifecycleState = UNPUBLISHED,
                ),
            )
            .build(brand)

        val response = brandUser.bulkUpdateProductLifecycleState(
            brandToken = brand.token.id,
            productTokens = listOf(product.token!!),
            state = PUBLISHED,
        )

        with(response) {
            assertThat(errors.keys.single()).isEqualTo(product.token)
            assertThat(errors.values.single())
                .isEqualTo("Unable to publish this product due to errors, please go to the product page for details.")
            assertThat(productsUpdated).isEqualTo(0)
        }
    }

    @Test
    @RunJobs
    fun `bulk publish of products should validate shipping details - PPOL`() {
        clock.setNow(NOON_UTC)
        val mediumShipDate = clock.currentDateTime().plusDays(5)
        val mediumShipDays = 5
        val largeShipDate = clock.currentDateTime().plusDays(10)
        val largeWindowDays = 5

        val mixedShippingProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = mediumShipDate,
                expectedShipWindowDays = mediumShipDays,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = largeShipDate,
                expectedShipWindowDays = largeWindowDays,
            )
            .build(brand)

        // expire the medium option
        clock.advance(6, TimeUnit.DAYS)
        taskRunner.runTask<ProductExpectedShipDateExpirationTask>()

        with(brandUser.getProduct(mixedShippingProduct.token!!)) {
            assertThat(this.lifecycleState).isEqualTo(PUBLISHED)

            assertThat(this.getOption("M").lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(this.getOption("L").lifecycleState).isEqualTo(PUBLISHED)
        }

        // expire the whole Product
        clock.advance(6, TimeUnit.DAYS)
        taskRunner.runTask<ProductExpectedShipDateExpirationTask>()
        with(brandUser.getProduct(mixedShippingProduct.token!!)) {
            assertThat(this.lifecycleState).isEqualTo(UNPUBLISHED)

            assertThat(this.getOption("M").lifecycleState).isEqualTo(UNPUBLISHED)
            // the last active option on a Product doesn't get unpublished, the Product itself does.
            // all products marked PUBLISHED on a product get validated when the Product gets re-published.
            assertThat(this.getOption("L").lifecycleState).isEqualTo(PUBLISHED)
        }

        val updateExpiredProductResponse = brandUser.bulkUpdateProductLifecycleState(
            brandToken = brand.token.id,
            productTokens = listOf(mixedShippingProduct.token!!),
            state = PUBLISHED,
        )

        with(updateExpiredProductResponse) {
            assertThat(errors.keys.single()).isEqualTo(mixedShippingProduct.token)
            assertThat(errors.values.single())
                .isEqualTo("Expected starting ship date must be in the future")
            assertThat(productsUpdated).isEqualTo(0)
        }
    }

    @Test
    @RunJobs
    fun `bulk unpublish doesn't care about preorder dates - PPOL`() {
        clock.setNow(NOON_UTC)
        val mediumShipDate = clock.currentDateTime().plusDays(5)
        val mediumShipDays = 5
        val largeShipDate = clock.currentDateTime().plusDays(10)
        val largeWindowDays = 5

        val mixedShippingProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = mediumShipDate,
                expectedShipWindowDays = mediumShipDays,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = largeShipDate,
                expectedShipWindowDays = largeWindowDays,
            )
            .build(brand)

        // expire the medium option
        clock.advance(6, TimeUnit.DAYS)
        taskRunner.runTask<ProductExpectedShipDateExpirationTask>()

        with(brandUser.getProduct(mixedShippingProduct.token!!)) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)

            assertThat(getOption("M").lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(getOption("L").lifecycleState).isEqualTo(PUBLISHED)
        }

        // bulk un-publish the product
        val response = brandUser.bulkUpdateProductLifecycleState(
            brandToken = brand.token.id,
            productTokens = listOf(mixedShippingProduct.token!!),
            state = UNPUBLISHED,
        )
        with(response) {
            assertThat(errors).isEmpty()
            assertThat(productsUpdated).isEqualTo(1)
        }

        with(brandUser.getProduct(mixedShippingProduct.token!!)) {
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)

            assertThat(getOption("M").lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(getOption("L").lifecycleState).isEqualTo(PUBLISHED)
        }
    }
}
