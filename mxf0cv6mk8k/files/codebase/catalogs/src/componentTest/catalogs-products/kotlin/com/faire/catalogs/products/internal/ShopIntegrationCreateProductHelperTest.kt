package com.faire.catalogs.products.internal

import com.faire.api.isBadRequest
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSourceTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSourceTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.internal.service.ShopIntegrationCreateProductHelper
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.images.FakeInternalImageServiceApi
import com.faire.images.ImagesCdnHostProvider
import com.faire.images.createImage
import com.faire.images.imageUrl
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource
import com.faire.product.ProductOptionDatabaseConstraints.BRAND_CODE_MAX_LENGTH
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.data.ProductVariationType.COLOR
import com.faire.proto.data.ProductVariationType.SIZE
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXPECTED_SHIP_DATE_DAYS_FROM_NOW = 30
private const val STOP_SELLING_AT_DAYS_FROM_NOW = 20
private const val EXPECTED_SHIP_WINDOW_DAYS = 14L

private object ShopIntegrationCreateProductHelperTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopIntegrationCreateProductHelperTest {
    @MiskTestModule
    private val module = ShopIntegrationCreateProductHelperTestModule

    @Inject
    private lateinit var helper: ShopIntegrationCreateProductHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.test")

        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `creates a product with options, images, prices, and taxonomy type`() {
        val hatsTaxonomyTypeToken = taxonomyTypeTestUtils.createTaxonomyTypeWithName("Hats")

        val redOptionImageUrl = imagesCdnHostProvider.imageUrl("red.png")
        val redOptionImageToken = uploadImage(redOptionImageUrl)
        val redOptionPrices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD")
        val redOptionToCreate = CreateInternalProductOption(
            idempotenceToken = "option1_idempotence_token",
            variations = listOf(Variation("color", "red")),
            imageTokens = listOf(redOptionImageToken),
            sku = "o1",
            lifecycleState = PUBLISHED,
            prices = redOptionPrices,
            tariffCode = "123456",
            weight = 10.0,
            massUnit = MassUnit.OUNCES,
        )

        val blueOptionImageUrl = imagesCdnHostProvider.imageUrl("blue.png")
        val blueOptionImageToken = uploadImage(blueOptionImageUrl)
        val blueOptionPrices = constructSingleInternalPrice(wholesalePriceCents = 20L, retailPriceCents = 30L, currency = "USD")
        val blueOptionToCreate = CreateInternalProductOption(
            idempotenceToken = "option2_idempotence_token",
            variations = listOf(Variation("color", "blue")),
            imageTokens = listOf(blueOptionImageToken),
            sku = "o2",
            lifecycleState = PUBLISHED,
            prices = blueOptionPrices,
            tariffCode = "234567",
            weight = 1.0,
            massUnit = MassUnit.POUNDS,
        )

        val optionToCreateWithoutWholesalePrice = CreateInternalProductOption(
            idempotenceToken = "option3_idempotence_token",
            variations = listOf(Variation("color", "green")),
            imageTokens = listOf(),
            sku = "o3",
            lifecycleState = PUBLISHED,
            prices = listOf(InternalProductOption.Price(wholesalePrice = null, retailPrice = moneyOf(20L, currencyCode = "USD"))),
            weight = 2.0,
            massUnit = MassUnit.GRAMS,
        )

        val optionToCreateWithoutRetailPrice = CreateInternalProductOption(
            idempotenceToken = "option4_idempotence_token",
            variations = listOf(Variation("color", "purple")),
            imageTokens = listOf(),
            sku = "o4-" + "haha".repeat(64), // Long SKU should be truncated to max length
            lifecycleState = PUBLISHED,
            prices = listOf(InternalProductOption.Price(wholesalePrice = moneyOf(20L, currencyCode = "USD"), retailPrice = null)),
            weight = 3.0,
            massUnit = MassUnit.KILOGRAMS,
        )

        val productImageUrl = imagesCdnHostProvider.imageUrl("product.png")
        val productImageToken = uploadImage(productImageUrl)
        val startTime = clock.currentTimeMillis()
        val colorValues = listOf("red", "blue", "green", "purple")
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            imageTokens = listOf(productImageToken),
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(
                listOf(
                    Entry(
                        name = "color",
                        values = colorValues,
                        entryValues = colorValues.map { Entry.Value(value_ = it, image = null) },
                        type = COLOR,
                    ),
                ),
            ),
            unitMultiplier = 4,
            minOrderQuantity = 4,
            options = listOf(
                redOptionToCreate,
                blueOptionToCreate,
                optionToCreateWithoutWholesalePrice,
                optionToCreateWithoutRetailPrice,
            ),
            description = "... some description ...",
            taxonomyTypeToken = hatsTaxonomyTypeToken.id,
            madeInCountry = ISO3166Alpha3.CAN,
        )

        val createdProduct = createProduct(productToCreate)
        createdProduct.assertMatchesInput(productToCreate, startTime, listOf(productImageUrl))

        val product = fetchProduct(createdProduct.token!!.toToken<PRODUCT>())
        val source = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = null,
            createdWith = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            createdWithApiPartnerToken = null,
        )
        assertThat(findCreationSourceForProduct(product.token!!)).isEqualTo(source)
        assertThat(findCreationSourceForProductOption(product.options[0].token!!)).isEqualTo(source)
        assertThat(product.taxonomyType!!.name).isEqualTo("Hats")
        assertThat(product.madeInCountry!!).isEqualTo("CAN")
        assertThat(product.unitMultiplier).isEqualTo(4)
        assertThat(product.minOrderQuantity).isEqualTo(4)

        val redOption = createdProduct.options.single { it.variations.single().value_ == "red" }
        redOption.assertMatchesInput(redOptionToCreate, startTime, listOf(redOptionImageUrl), redOptionPrices)

        val blueOption = createdProduct.options.single { it.variations.single().value_ == "blue" }
        blueOption.assertMatchesInput(blueOptionToCreate, startTime, listOf(blueOptionImageUrl), blueOptionPrices)

        val greenOption = createdProduct.options.single { it.variations.single().value_ == "green" }
        greenOption.assertMatchesInput(
            optionToCreateWithoutWholesalePrice,
            startTime,
            listOf(),
            // We set up a $0 price when there is an empty one to satisfy the PriceValidator
            constructSingleInternalPrice(wholesalePriceCents = 0L, retailPriceCents = 20L, currency = "USD"),
        )

        val purpleOption = createdProduct.options.single { it.variations.single().value_ == "purple" }
        purpleOption.assertMatchesInput(
            optionToCreateWithoutRetailPrice,
            startTime,
            listOf(),
            constructSingleInternalPrice(wholesalePriceCents = 20L, retailPriceCents = 0L, currency = "USD"),
        )
    }

    @Test
    fun `create product is idempotent for repeated calls with the same idempotence token`() {
        val productToCreate = constructProductWithSingleOptionWithPrices(
            i = 1,
            prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD"),
        )
        val startTime = clock.currentTimeMillis()

        val createdProduct = createProduct(productToCreate)

        repeat(3) {
            clock.advance(1000L)
            val createdProductN = createProduct(productToCreate)
            assertThat(createdProductN.token).isEqualTo(createdProduct.token)
            assertThat(createdProductN.createdAt).isEqualTo(startTime)
            assertThat(createdProductN.updatedAt).isEqualTo(startTime)
        }
    }

    @Test
    fun `defaults unitMultiplier and minOrderQuantity to zero when not provided`() {
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            lifecycleState = DRAFT,
            unitMultiplier = null,
            minOrderQuantity = null,
            variationMap = ProductVariationMap(listOf(Entry("color", listOf("red")))),
            options = listOf(
                CreateInternalProductOption(
                    idempotenceToken = "option_idempotence_token",
                    variations = listOf(Variation("color", "red")),
                    sku = "o1",
                    lifecycleState = PUBLISHED,
                    prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD"),
                ),
            ),
            description = "test",
        )

        createProduct(productToCreate)

        val product = fetchProduct(brand.token).single()
        assertThat(product.unitMultiplier).isEqualTo(0)
        assertThat(product.minOrderQuantity).isEqualTo(0)
    }

    @Test
    fun `creates a product when some images need to be fetched from the fallback source`() {
        val missingImageToken1 = "i_1".toToken<IMAGE>().id
        val missingImageToken2 = "i_2".toToken<IMAGE>().id
        internalImageServiceApi.addFakeImages(missingImageToken1, missingImageToken2)

        val productWithUnreplicatedImage = constructProductWithSingleOptionWithPrices(
            i = 1,
            prices = listOf(InternalProductOption.Price(wholesalePrice = moneyOf(10L, "USD"))),
        ).run {
            copy(
                imageTokens = listOf(missingImageToken1),
                options = options.map { it.copy(imageTokens = listOf(missingImageToken2)) },
            )
        }

        createProduct(productWithUnreplicatedImage)
    }

    @Test
    fun `allows sales when out of stock when requested`() {
        val product = constructProductWithSingleOptionWithPrices(i = 1, prices = listOf()).copy(allowSalesWhenOutOfStock = true)

        createProduct(product)

        assertThat(fetchProduct(brand.token).single { it.name == "product_name_1" }.allowSalesWhenOutOfStock).isTrue()
    }

    @Test
    fun `does not allow sales when out of stock when the field is unset`() {
        val product = constructProductWithSingleOptionWithPrices(i = 1, prices = listOf())

        createProduct(product)

        assertThat(fetchProduct(brand.token).single { it.name == "product_name_1" }.allowSalesWhenOutOfStock).isFalse()
    }

    @Test
    fun `pauses sales on an option created with zero available units`() {
        val product = constructProductWithSingleOptionWithPrices(i = 1, prices = listOf())
        val productWithZeroUnits = product.copy(
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = product.options.map { it.copy(availableUnits = 0) },
        )

        createProduct(productWithZeroUnits)

        assertThat(fetchProduct(brand.token).single { it.name == "product_name_1" }.options.single().state).isEqualTo(SALES_PAUSED)
    }

    @Test
    fun `creates an option as untracked when available units are unset`() {
        val product = constructProductWithSingleOptionWithPrices(i = 1, prices = listOf())

        createProduct(product)

        assertThat(fetchProduct(brand.token).single { it.name == "product_name_1" }.options.single().state).isEqualTo(FOR_SALE)
    }

    @Test
    fun `creates a product option with no prices`() {
        createProduct(constructProductWithSingleOptionWithPrices(i = 1, prices = listOf()))

        val option = fetchProduct(brand.token).single { it.name == "product_name_1" }.options.single()

        assertThat(option.prices).isEmpty()
    }

    @Test
    fun `creates product option prices with correct geoConstraints for each currency`() {
        val usdPrice = InternalProductOption.Price(wholesalePrice = moneyOf(10L, "USD"), retailPrice = moneyOf(20L, "USD"))
        val cadPrice = InternalProductOption.Price(wholesalePrice = moneyOf(15L, "CAD"), retailPrice = moneyOf(30L, "CAD"))
        val eurPrice = InternalProductOption.Price(wholesalePrice = moneyOf(4L, "EUR"), retailPrice = moneyOf(8L, "EUR"))
        val gbpPrice = InternalProductOption.Price(wholesalePrice = moneyOf(3L, "GBP"), retailPrice = moneyOf(6L, "GBP"))
        val audPrice = InternalProductOption.Price(wholesalePrice = moneyOf(12L, "AUD"), retailPrice = moneyOf(24L, "AUD"))

        createProduct(
            constructProductWithSingleOptionWithPrices(
                i = 1,
                prices = listOf(usdPrice, cadPrice, eurPrice, gbpPrice, audPrice),
            ),
        )

        val option = fetchProduct(brand.token).single { it.name == "product_name_1" }.options.single()

        fun geoConstraintFor(currency: CurrencyUnit) = option.prices.single {
            it.wholesalePrice!!.currencyUnit().toFaireCurrencyUnit() == currency
        }.geoConstraint

        assertThat(geoConstraintFor(CurrencyUnit.USD)).isEqualTo(GeoConstraint(country = ISO3166Alpha3.USA))
        assertThat(geoConstraintFor(CurrencyUnit.GBP)).isEqualTo(GeoConstraint(country = ISO3166Alpha3.GBR))
        assertThat(geoConstraintFor(CurrencyUnit.EUR)).isEqualTo(GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION))
        assertThat(geoConstraintFor(CurrencyUnit.CAD)).isEqualTo(GeoConstraint(country = ISO3166Alpha3.CAN))
        assertThat(geoConstraintFor(CurrencyUnit.AUD)).isEqualTo(GeoConstraint(country = ISO3166Alpha3.AUS))
    }

    @Test
    fun `throws when referenced images are not found`() {
        val optionToCreate = CreateInternalProductOption(
            idempotenceToken = "option1_idempotence_token",
            variations = listOf(Variation("color", "red")),
            imageTokens = listOf("i_option"),
            sku = "o1",
            lifecycleState = PUBLISHED,
        )
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            imageTokens = listOf("i_product"),
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(listOf(Entry("color", listOf("red")))),
            options = listOf(optionToCreate),
        )

        assertThatThrownBy {
            createProduct(productToCreate)
        }.isBadRequest("image [i_product, i_option] not found")
    }

    @Test
    fun `creates product options with valid GTINs`() {
        val imageToken = uploadImage(imagesCdnHostProvider.imageUrl("i.jpg"))
        val optionToCreate = CreateInternalProductOption(
            idempotenceToken = "token",
            gtin = "12345670",
            lifecycleState = PUBLISHED,
            prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD"),
        )
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "token",
            name = "product_name",
            lifecycleState = PUBLISHED,
            imageTokens = listOf(imageToken),
            options = listOf(optionToCreate),
            unitMultiplier = 1L,
            variationMap = ProductVariationMap(),
        )

        createProduct(productToCreate)

        assertThat(fetchProduct(brand.token).single().options.single().gtin).isEqualTo("12345670")
    }

    @Test
    fun `trims product option name down to 191 characters`() {
        val prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD")
        val variationValue120Chars1 = "a".repeat(120)
        val variationValue120Chars2 = "b".repeat(120)

        val optionToCreate = CreateInternalProductOption(
            idempotenceToken = "option_idempotence_token",
            variations = listOf(
                Variation("color", variationValue120Chars1),
                Variation("size", variationValue120Chars2),
            ),
            sku = "o1",
            lifecycleState = PUBLISHED,
            prices = prices,
        )
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "name",
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(
                listOf(
                    Entry(name = "color", values = listOf(variationValue120Chars1), type = COLOR),
                    Entry(name = "size", values = listOf(variationValue120Chars2), type = SIZE),
                ),
            ),
            options = listOf(optionToCreate),
            description = "....",
        )

        createProduct(productToCreate)

        transactor.callPrimaryReadOnly { session ->
            val dbOption = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductOptionTable).first()!!
            }
            assertThat(dbOption.getUntranslatedName()).isEqualTo("$variationValue120Chars1 / $variationValue120Chars2".take(191))
        }
    }

    @Test
    fun `returns the existing product when the idempotence token matches`() {
        val prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD")
        val optionToCreate = CreateInternalProductOption(
            idempotenceToken = "option_idempotence_token",
            variations = listOf(Variation("color", "green")),
            sku = "o1",
            lifecycleState = PUBLISHED,
            prices = prices,
        )
        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(listOf(Entry("color", listOf("green")))),
            options = listOf(optionToCreate),
            description = "....",
        )

        val createdProduct = createProduct(productToCreate)

        with(createProduct(productToCreate)) {
            assertThat(token).isEqualTo(createdProduct.token!!)
            assertThat(idempotenceToken).isEqualTo(createdProduct.idempotenceToken!!)
            assertThat(lifecycleState).isEqualTo(createdProduct.lifecycleState)
        }

        deleteProduct(createdProduct.token!!.toToken())

        with(createProduct(productToCreate)) {
            assertThat(token).isEqualTo(createdProduct.token!!)
            assertThat(idempotenceToken).isEqualTo(createdProduct.idempotenceToken!!)
            assertThat(lifecycleState).isEqualTo(SOFT_DELETED)
        }
    }

    @Test
    fun `creates preorder options with their ship window and order deadline`() {
        val shipDateMillis = preorderDateMillisInDays(EXPECTED_SHIP_DATE_DAYS_FROM_NOW)
        val stopSellingAtMillis = preorderDateMillisInDays(STOP_SELLING_AT_DAYS_FROM_NOW)
        val productToCreate = constructPublishedProductWithOption(
            constructPublishedOption().copy(
                orderabilityType = PREORDER,
                expectedShipDate = shipDateMillis,
                expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
                stopSellingAt = stopSellingAtMillis,
            ),
        )

        val createdOption = createProduct(productToCreate).options.single()

        with(fetchProduct(brand.token).single().options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(shipDateMillis)
            assertThat(expectedShipWindowDays).isEqualTo(EXPECTED_SHIP_WINDOW_DAYS)
            assertThat(stopSellingAt).isEqualTo(stopSellingAtMillis)
        }
        with(createdOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(shipDateMillis)
            assertThat(expectedShipWindowDays).isEqualTo(EXPECTED_SHIP_WINDOW_DAYS)
            assertThat(stopSellingAt).isEqualTo(stopSellingAtMillis)
        }
    }

    @Test
    fun `creates options as immediate when orderability fields are unset`() {
        val createdOption = createProduct(constructPublishedProductWithOption(constructPublishedOption()))
            .options.single()

        with(fetchProduct(brand.token).single().options.single()) {
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(expectedShipDate).isNull()
            assertThat(stopSellingAt).isNull()
        }
        with(createdOption) {
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(expectedShipDate).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `ignores past preorder dates on options that are not preorders`() {
        val productToCreate = constructPublishedProductWithOption(
            constructPublishedOption().copy(
                orderabilityType = IMMEDIATE,
                expectedShipDate = preorderDateMillisInDays(-STOP_SELLING_AT_DAYS_FROM_NOW),
                expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
                stopSellingAt = preorderDateMillisInDays(-EXPECTED_SHIP_DATE_DAYS_FROM_NOW),
            ),
        )

        createProduct(productToCreate)

        with(fetchProduct(brand.token).single().options.single()) {
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `creates a draft product with a preorder option that has no ship date`() {
        val productToCreate = constructPublishedProductWithOption(
            constructPublishedOption().copy(orderabilityType = PREORDER),
        ).copy(lifecycleState = DRAFT)

        createProduct(productToCreate)

        val product = fetchProduct(brand.token).single()
        assertThat(product.lifecycleState).isEqualTo(DRAFT)
        with(product.options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
        }
    }

    @Test
    fun `rejects a published product with a preorder option that has no ship date`() {
        val productToCreate = constructPublishedProductWithOption(
            constructPublishedOption().copy(orderabilityType = PREORDER),
        )

        assertThatThrownBy { createProduct(productToCreate) }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
        assertThat(fetchProduct(brand.token)).isEmpty()
    }

    /**
     * Catalogs stores preorder dates at 12:59:59, so inputs already at that time round-trip unchanged.
     */
    private fun preorderDateMillisInDays(days: Int): Long {
        return clock.currentDateTime().plusDays(days).withTime(12, 59, 59, 0).millis
    }

    private fun constructPublishedOption(): CreateInternalProductOption {
        return CreateInternalProductOption(
            idempotenceToken = "option_idempotence_token",
            variations = listOf(Variation(name = "color", value_ = "red")),
            sku = "o1",
            lifecycleState = PUBLISHED,
            prices = constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "USD"),
        )
    }

    private fun constructPublishedProductWithOption(option: CreateInternalProductOption): CreateInternalProduct {
        return CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            lifecycleState = PUBLISHED,
            imageTokens = listOf(uploadImage(imagesCdnHostProvider.imageUrl("product.jpg"))),
            unitMultiplier = 1L,
            variationMap = ProductVariationMap(
                entries = listOf(Entry(name = "color", values = option.variations.map { it.value_!! })),
            ),
            options = listOf(option),
        )
    }

    private fun createProduct(product: CreateInternalProduct) = helper.createProduct(
        InternalCreateProductRequest(brandToken = brand.token.id, product = product),
    ).product!!

    private fun deleteProduct(productToken: Token<PRODUCT>) {
        productLifecycleStateService.deleteProduct(productToken, source = null)
    }

    private fun uploadImage(url: String): String {
        return serviceEventFixture.createImage(Image(url = url)).token.id
    }

    private fun fetchProduct(productToken: Token<PRODUCT>): Product {
        return fetchProduct(brand.token).single { it.token == productToken.id }
    }

    private fun findCreationSourceForProduct(productToken: String): ProductCreationSource? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductCreationSourceTable) { sources ->
                addEq(sources.productToken, productToken.toToken<PRODUCT>())
                orderAsc(sources.id)
            }.uniqueResult()?.toProto()
        }
    }

    private fun findCreationSourceForProductOption(productOptionToken: String): ProductCreationSource? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductOptionCreationSourceTable) { sources ->
                addEq(sources.productOptionToken, productOptionToken.toToken<PRODUCT_OPTION>())
            }.uniqueResult()?.toProto()
        }
    }

    private fun fetchProduct(brandToken: Token<BRAND>): List<Product> {
        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.brandToken, brandToken)
            }.list()

            val products = wireAdapter.toWire(dbProducts).associateBy { it.token }
            dbProducts.map { dbProduct ->
                products.getValue(dbProduct.token.id)
                    .copy(options = wireAdapter.toWire(dbProduct.optionsIncludingDeleted))
            }
        }
    }

    private fun constructProductWithSingleOptionWithPrices(
        i: Int,
        prices: List<InternalProductOption.Price>,
    ): CreateInternalProduct {
        val optionToCreateWithPrices = CreateInternalProductOption(
            idempotenceToken = "option${i}_idempotence_token",
            variations = listOf(Variation("color", "red")),
            sku = "o$i",
            lifecycleState = PUBLISHED,
            prices = prices,
        )

        return CreateInternalProduct(
            idempotenceToken = "product${i}_idempotence_token",
            name = "product_name_$i",
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(listOf(Entry("color", listOf("red")))),
            options = listOf(optionToCreateWithPrices),
        )
    }

    private fun constructSingleInternalPrice(
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: String,
    ): List<InternalProductOption.Price> {
        return listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
                retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
            ),
        )
    }
}

private fun InternalProductOption.assertMatchesInput(
    inputOption: CreateInternalProductOption,
    createTime: Long,
    imageUrls: List<String>,
    expectedPrices: List<InternalProductOption.Price>,
) {
    assertThat(idempotenceToken).isEqualTo(inputOption.idempotenceToken)
    assertThat(variations).isEqualTo(inputOption.variations)
    assertThat(images.map { it.url!!.toHttpUrl().encodedPath })
        .containsExactlyInAnyOrderElementsOf(imageUrls.map { it.toHttpUrl().encodedPath })
    assertThat(sku).isEqualTo(inputOption.sku?.take(BRAND_CODE_MAX_LENGTH))
    assertThat(lifecycleState).isEqualTo(inputOption.lifecycleState)
    assertThat(tariffCode).isEqualTo(inputOption.tariffCode)
    assertThat(prices).containsExactlyElementsOf(expectedPrices)
    assertThat(weight).isEqualTo(inputOption.weight)
    assertThat(massUnit).isEqualTo(inputOption.massUnit)

    assertThat(token).startsWith("po_")
    assertThat(name).isEqualTo(variations.map { it.value_ }.joinToString(separator = " / "))
    assertThat(createdAt).isEqualTo(createTime)
    assertThat(updatedAt).isEqualTo(createTime)
}

private fun InternalProduct.assertMatchesInput(
    inputProduct: CreateInternalProduct,
    createTime: Long,
    imageUrls: List<String>,
) {
    assertThat(idempotenceToken).isEqualTo(inputProduct.idempotenceToken)
    assertThat(name).isEqualTo(inputProduct.name)
    assertThat(images.map { it.url!!.toHttpUrl().encodedPath })
        .containsExactlyInAnyOrderElementsOf(imageUrls.map { it.toHttpUrl().encodedPath })
    assertThat(lifecycleState).isEqualTo(inputProduct.lifecycleState)
    assertThat(variationMap).isEqualTo(inputProduct.variationMap)
    assertThat(options).hasSize(inputProduct.options.size)
    assertThat(description).isEqualTo(inputProduct.description)

    assertThat(token).startsWith("p_")
    assertThat(createdAt).isEqualTo(createTime)
    assertThat(updatedAt).isEqualTo(createTime)
}
