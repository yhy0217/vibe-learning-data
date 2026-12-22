package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.ApiException
import com.faire.api.SessionException
import com.faire.api.hasLocalizedMessage
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isInstanceOf
import com.faire.api.isNotFound
import com.faire.api.isServiceException
import com.faire.api.isUnauthorized
import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.invoices.BrandInvoiceProductSettings.ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817
import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator.Companion.MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS
import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator.Companion.MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.ProductTaxonomyTypeSourceQueries
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.catalogs.settings.PreorderSettings
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.ITA_5_VAT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.isDefaultOption
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.time.TestClock
import com.faire.images.FakeInternalImageServiceApi
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.ProductImageTags.DEFAULT_PRODUCT_IMAGE_TAG
import com.faire.product.ProductPriceSettings
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.getDefaultOption
import com.faire.product.getOption
import com.faire.product.getOptionByName
import com.faire.product.redOption
import com.faire.product.setTimeForPreorderDates
import com.faire.product.task.TestTariffCodePredictor
import com.faire.product.updateAllOptionPrices
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.data.Address
import com.faire.proto.data.ApiError
import com.faire.proto.data.BrandInvoice
import com.faire.proto.data.CreateBrandInvoiceRequest
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.retailers.internal_service.InternalGetProductTaxProfileResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.service.LocalizedMessage
import com.faire.settings.PredefinedTokensSetting
import com.faire.settings.SettingsMutator
import com.faire.tax.FakeInternalProductTaxProfilesServiceApi
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.webserver.EndpointExceptionWrapper
import com.google.common.hash.HashCode
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.failBecauseExceptionWasNotThrown
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.retailers.internal_service.ReducedTaxRate as ProtoReducedTaxRate

private const val ACTIVE_OPTION_STRING = "Active Product Option"
private const val INACTIVE_OPTION_STRING = "Inactive Product Option"
private const val BACKORDERED_OPTION_STRING = "Backordered Product Option"
private const val FBF_INVENTORY_DELETION_ERROR =
    "This item cannot be deleted because Faire still has inventory for it. Please reach out to support."

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var tariffCodePredictor: TestTariffCodePredictor

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var internalProductTaxProfilesServiceApi: FakeInternalProductTaxProfilesServiceApi

    @Inject
    private lateinit var creationSourceTestUtils: CatalogProductCreationSourceTestUtils

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var locationInventoryFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brand = testScenario.brand
        adminUser = testScenario.adminUserTester
        retailerUser = testScenario.retailerUserTester
        brandUser = testScenario.brandUserTester

        val autReducedRateHash = HashCode.fromBytes(ReducedTaxRate.hashReducedTaxRates(listOf(ITA_5_VAT))).toString()
        internalProductTaxProfilesServiceApi.responses[autReducedRateHash] = InternalGetProductTaxProfileResponse(
            reducedRatesHash = autReducedRateHash,
            reducedRates = listOf(ProtoReducedTaxRate.ITA_5_VAT),
        )

        settingsMutator.writeSingleValue(ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817, false)
    }

    @Test
    @RunJobs
    fun `update product`() {
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.single()

        val initialTime = clock.currentDateTime()
        assertThat(brandUser.getProduct(product.token!!).isNew).isTrue()

        clock.advance(30, TimeUnit.MINUTES)

        val newMeasurements = Measurements(
            massUnit = MassUnit.KILOGRAMS,
            weight = 0.45,
            distanceUnit = DistanceUnit.CENTIMETERS,
            length = 1.23,
            width = 2.34,
            height = 3.45,
        )

        tariffCodePredictor.setPrediction(product.token!!.toToken(), "13.03.16")

        val newMap =
            product.variationMap!!.copy(entries = listOf(ProductVariationMap.Entry("name", listOf("v1", "v2"))))

        val updatingProduct = Product(
            token = product.token,
            brandToken = product.brandToken,
            lifecycleState = UNPUBLISHED,
            variationMap = newMap,
            unitMultiplier = 6L,
            name = "New name",
            images = listOf(Image(url = "http://example.com/1.png")),
            productInformation = listOf(
                ProductInformation(
                    fieldName = APPAREL_FABRIC_CONTENT,
                    fieldContent = "Springy fabric",
                ),
            ),
            options = listOf(
                productOption.copy(
                    variations = listOf(ProductVariation("name", "v1")),
                    measurements = newMeasurements,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("name", "v2")),
                    description = "new option description",
                    tariffCode = "13.03.14",
                    images = listOf(), // No images
                ),
            ),
        ).updateAllOptionPrices(
            buildUsaPrice(wholesalePriceMinor = 40_55L, retailPriceMinor = 85_95L),
        )

        val productsResponse = brandUser.updateProduct(updatingProduct)

        val updatedProduct = productsResponse.product!!
        with(updatedProduct) {
            assertLifecycleState(UNPUBLISHED)
            assertThat(wholesalePriceCents).isEqualTo(40_55L)
            assertThat(retailPriceCents).isEqualTo(85_95L)
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(token).isEqualTo(product.token)
            assertThat(brandToken).isEqualTo(product.brandToken)
            assertThat(description).isEqualTo(product.description)
            assertThat(name).isEqualTo("New name")
            assertThat(shortDescription).isEqualTo(product.shortDescription)
            // TODO(shawn): assertThat(url).isEqualTo("https://www.newurl.com/")
            assertThat(images[0].url).isEqualTo("http://example.com/1.png")
            assertThat(productInformation[0].fieldName).isEqualTo(APPAREL_FABRIC_CONTENT)
            assertThat(productInformation[0].fieldContent).isEqualTo("Springy fabric")
            assertThat(firstPurchasableAt).isEqualTo(initialTime.millis)
            assertThat(isNew).isTrue()
        }

        for (option in updatedProduct.options) {
            assertThat(option.wholesalePriceCents).isEqualTo(40_55L)
            assertThat(option.retailPriceCents).isEqualTo(85_95L)
            assertThat(option.unitMultiplier).isEqualTo(6L)
            assertThat(option.predictedTariffCode).isEqualTo("13.03.16")
        }

        assertThat(updatedProduct.getOption("v1").tariffCode).isNull()
        assertThat(updatedProduct.getOption("v1").measurements).isEqualTo(newMeasurements)
        assertThat(updatedProduct.getOption("v2").tariffCode).isEqualTo("130314")
        with(updatedProduct.getOption("v2").measurements!!) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
            assertThat(distanceUnit).isNull()
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }

        assertThat(updatedProduct.brandToken).isEqualTo(product.brandToken)

        clock.advance(60, TimeUnit.DAYS)
        assertThat(brandUser.getProduct(product.token!!).isNew).isFalse()
    }

    @Test
    fun `update product type and tags`() {
        val product = productBuilderProvider.get()
            .setImages(
                listOf(
                    Image(
                        url = "https://img.url.com",
                        type = Image.Type.PRODUCT,
                        tags = listOf("ctag1", "ctag2"),
                    ),
                ),
            )
            .build(brand)

        with(product.images[0]) {
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(tags)
                .containsExactlyInAnyOrder(DEFAULT_PRODUCT_IMAGE_TAG, "Product", "ctag1", "ctag2")
        }

        val productUpdate = product.copy(
            images = listOf(
                Image(
                    url = "https://img.url.com",
                    type = Image.Type.LIFESTYLE,
                    tags = listOf("Product", "ctag1", "ctag2"),
                ),
            ),
        )

        brandUser.updateProduct(productUpdate)
        with(brandUser.getProduct(product.token!!).images[0]) {
            assertThat(type).isEqualTo(Image.Type.LIFESTYLE)
            assertThat(tags)
                .containsExactlyInAnyOrder(DEFAULT_PRODUCT_IMAGE_TAG, "Lifestyle", "ctag1", "ctag2")
        }
    }

    @Test
    fun `resetting product option to default clears option image`() {
        var product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")), "red")
            .build(brand)

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    product.options.single().toBrandProductOptionUpdate().copy(
                        images = listOf(Image(url = "https://example.com/image.jpg")),
                    ),
                ),
            ),
        )

        product = brandUser.getProduct(product.token!!)

        with(brandUser.getProduct(product.token!!).options.single()) {
            assertThat(isDefaultOption()).isFalse()
            assertThat(images).isNotEmpty()
        }

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                variationMap = product.variationMap!!.copy(entries = listOf()),
                options = listOf(
                    product.options.single().toBrandProductOptionUpdate().copy(
                        variations = listOf(),
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(product.token!!).options.single()) {
            assertThat(isDefaultOption()).isTrue()
            assertThat(images).isEmpty()
        }
    }

    @Test
    fun `adding back variation to default-option product allows brand to add a product option image`() {
        var product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")), "red")
            .build(brand)

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    product.options.single().toBrandProductOptionUpdate().copy(
                        images = listOf(Image(url = "https://example.com/image.jpg")),
                    ),
                ),
            ),
        )

        product = brandUser.getProduct(product.token!!)

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                variationMap = product.variationMap!!.copy(entries = listOf()),
                options = listOf(
                    product.options.single().toBrandProductOptionUpdate().copy(
                        variations = listOf(),
                    ),
                ),
            ),
        )

        // should have no image on option now

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                variationMap = product.variationMap!!.copy(
                    entries = listOf(ProductVariationMap.Entry("Color", listOf("red"))),
                ),
                options = listOf(
                    product.options.single().toBrandProductOptionUpdate().copy(
                        variations = listOf(ProductVariation("Color", "red")),
                        images = listOf(Image(url = "https://example.com/image.jpg")),
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(product.token!!).options.single()) {
            assertThat(isDefaultOption()).isFalse()
            assertThat(images).isNotEmpty()
        }
    }

    @Test
    fun `product cannot be updated by other brand user`() {
        val product = productBuilderProvider.get().build(brand)
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUserTester = brandUserTesterFactory.signUp(otherBrand)

        assertThatThrownBy {
            otherBrandUserTester.updateProduct(product)
        }.isInstanceOf<SessionException>()

        // Even if frontend passes the wrong brand token, we should still validate against the actual owner
        assertThatThrownBy {
            otherBrandUserTester.updateProduct(
                product.copy(brandToken = otherBrand.token.id),
            )
        }.isInstanceOf<SessionException>()
    }

    @Test
    @RunJobs
    fun `update product name bumps the DbLocalizedData version`() {
        val product = productBuilderProvider.get()
            .setName("Old name")
            .setDescription("Description")
            .setShortDescription("Short description")
            .build(brand)

        val initialVersion = transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            dbProduct.getDataForLocale(LocaleKey.ENGLISH)!!.version
        }

        val updatingProduct = product.copy(name = "New name")
        val updatedProduct = brandUser.updateProduct(updatingProduct).product!!
        assertThat(updatedProduct.name).isEqualTo("New name")

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.getDataForLocale(LocaleKey.ENGLISH)!!.version).isGreaterThan(initialVersion)
        }
    }

    @Test
    fun `update product handles long descriptions as expected`() {
        // We use a "sentence" because the truncating logic uses dots to decide where to cut.
        val fortyTwoCharSentence = "a".repeat(41) + "."
        val maximumDescription = 3000
        val longDescription = fortyTwoCharSentence.repeat(71)
        assertThat(longDescription).hasSizeLessThan(maximumDescription)
        val overlyLongDescription = fortyTwoCharSentence.repeat(72)
        assertThat(overlyLongDescription).hasSizeGreaterThan(maximumDescription)

        val product = productBuilderProvider.get().build(brand)

        with(brandUser.updateProduct(product.copy(description = longDescription))) {
            assertThat(this.product!!.description).isEqualTo(longDescription)
        }

        // The expected behavior is to store the overly long description, but truncate it on return:
        with(brandUser.updateProduct(product.copy(description = overlyLongDescription)).product!!) {
            assertThat(description).isNotEqualTo(longDescription)
            assertThat(description).isNotEqualTo(overlyLongDescription)
            assertThat(description).endsWith(".")
            assertThat(description).hasSizeBetween(maximumDescription * 65 / 100, maximumDescription)
        }
    }

    @Test
    fun `create product with price only on options`() {
        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        active = true,
                        wholesalePriceCents = 117_00L,
                        retailPriceCents = 343_00L,
                    ),
                ),
            )
            .build(brand)

        with(product.options.single()) {
            assertThat(findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents).isEqualTo(117_00L)
            assertThat(findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents).isEqualTo(343_00L)
            assertThat(unitMultiplier).isEqualTo(6L)
        }
    }

    @Test
    fun `update product option within product`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Large")
            .build(brand)

        val productOption = product.getOption("Large")

        val updatedOption = productOption.copy(brandCode = "4567")

        val updatedProduct = product.copy(options = listOf(product.getOption("Small"), updatedOption))

        val response = brandUser.updateProduct(updatedProduct)

        with(response.product!!.getOption("Large")) {
            assertThat(name).isEqualTo(productOption.name)
            assertThat(brandCode).isEqualTo("4567")
        }
    }

    @Test
    fun `update deleted product option within product`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Large")
            .build(brand)

        val productOption = product.getOption("Large")
        assertThat(brandUser.deleteProductOption(productOption.productToken!!, productOption.token!!)).isTrue()

        val updatedOption = productOption.copy(
            brandCode = "4567",
            tariffCode = "123123",
            lifecycleState = SOFT_DELETED,
        )

        val updatedProduct = product.copy(options = listOf(product.getOption("Small"), updatedOption))

        val response = brandUser.updateProduct(updatedProduct)
        assertThat(response.product!!.options.single().token).isNotEqualTo(productOption.token)

        with(brandUser.allProducts.single().options.single { it.token == productOption.token }) {
            assertThat(name).isEqualTo(productOption.name)
            assertThat(brandCode).isEqualTo("4567")
            assertThat(tariffCode).isEqualTo("123123")
        }
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `log warning when product-level pre-orderability fields set during create`() {
        productBuilderProvider.get().setPreorderable(true)
            .setExpectedShipDate(clock.currentDateTime().plusDays(1).millis).build(brand)
        assertThat(TestWarningAppender.takeLastMessageContaining("preorderable")).isEqualTo(
            "Product: [null] has product level preorderable fields set" +
                ", updated via ADMIN_BULK_IMPORT_CSV",
        )
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `log warning when product-level pre-orderability fields set during update`() {
        val product = productBuilderProvider.get().build(brand)
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                preorderable = true,
                expectedShipDate = clock.currentDateTime().plusDays(1).millis,
            ),
        )
        assertThat(TestWarningAppender.takeLastMessageContaining("preorderable")).isEqualTo(
            "Product: [${product.token}] has product level preorderable fields set" +
                ", updated via BRAND_PORTAL_SINGLE_PRODUCT",
        )
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `log warning when product-level order by date is set during update `() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S").build(brand)
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                preorderable = true,
                expectedShipDate = clock.currentDateTime().plusDays(1).millis,
                orderByDate = clock.currentDateTime().plusDays(1).millis,
                options = listOf(
                    product.options.single().copy(
                        variations = listOf(ProductVariation("Size", "S")),
                        stopSellingAt = clock.currentDateTime().plusDays(1).millis,
                        orderabilityType = PREORDER,
                        expectedShipDate = clock.currentDateTime().plusDays(5).millis,
                        expectedShipWindowDays = 3,
                    ).toBrandProductOptionUpdate(),
                ),
            ),
        )
        assertThat(TestWarningAppender.takeLastMessageContaining("OrderByDate")).isEqualTo(
            "OrderByDate is not supported for product ${product.token} updated with BRAND_PORTAL_SINGLE_PRODUCT",
        )
    }

    @Test
    @RunJobs
    fun `order by date is computed from stopSellingAt when option-level preorders are enabled`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .addProductOptionVariant("Size", "M")
            .build(brand)
        val minStopSellingAt = clock.currentDateTime().plusDays(1)
        val response = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    product.options[0].copy(
                        stopSellingAt = minStopSellingAt.millis,
                        orderabilityType = PREORDER,
                        expectedShipDate = minStopSellingAt.plusDays(5).millis,
                        expectedShipWindowDays = 3,
                    ).toBrandProductOptionUpdate(),
                    product.options[1].copy(
                        stopSellingAt = minStopSellingAt.plusDays(2).millis,
                        orderabilityType = PREORDER,
                        expectedShipDate = minStopSellingAt.plusDays(10).millis,
                        expectedShipWindowDays = 3,
                    ).toBrandProductOptionUpdate(),
                ),
            ),
        )
        assertThat(response.product!!.orderByDate).isEqualTo(minStopSellingAt.setTimeForPreorderDates().millis)
    }

    @Test
    fun `add product option within product`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "Green")
            .build(brand)

        val newOption = ProductOption(
            variations = listOf(ProductVariation("Color", "Black")),
            brandCode = "4567",
            wholesalePriceCents = product.options.single().findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents!!,
            retailPriceCents = product.options.single().findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents!!,
        )

        val newOptions = product.options + newOption

        val newMap = product.variationMap!!.copy(
            entries = product.variationMap!!.entries.map { it.copy(values = it.values + "Black") },
        )

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                options = newOptions,
                variationMap = newMap,
            ),
        ).product!!

        assertThat(updatedProduct.options.size).isEqualTo(product.options.size + 1)
        assertThat(updatedProduct.getOption("Black").brandCode).isEqualTo("4567")
    }

    @Test
    fun `update product option sku to empty`() {
        val product = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Colour", value_ = "Red")),
                brandCode = "TEST",
            )
            .build(brand)
        assertThat(brandUser.getProduct(product.token!!).options.single().brandCode).isEqualTo("TEST")

        val updatedOption = product.options.single().copy(brandCode = "")
        val updatedProduct = product.copy(options = listOf(updatedOption))

        with(brandUser.updateProduct(updatedProduct).product!!.options.single()) {
            assertThat(name).isEqualTo("Red")
            assertThat(brandCode).isEmpty()
        }
    }

    @Test
    fun `cannot activate deleted product`() {
        val product = brandUser.updateProduct(productBuilderProvider.get().build(brand)).product!!
        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.updateProduct(product.copy(lifecycleState = PUBLISHED))
        }.isBadRequest("Cannot activate a deleted product")
    }

    @Test
    fun `delete product option`() {
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")), "red")
            .addProductOption(listOf(ProductVariation("Color", "Periwinkle")), "periwinkle")
            .build(brand)

        val deletedOptionToken = product.getOption("Red").token
        brandUser.deleteProductOption(product.token!!, deletedOptionToken!!)

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options).hasSize(product.options.size - 1)
            assertThat(options.map { it.token }).doesNotContain(deletedOptionToken)
        }
    }

    @Test
    fun `deleting product options`() {
        val product = productBuilderProvider.get()
            .setName("Coffee mug")
            .addProductOptionVariant("Color", "Black")
            .addProductOptionVariant("Color", "Dark Gray")
            .addProductOptionVariant("Color", "Light Gray")
            .build(brand)

        brandUser.deleteProductOption(product.token!!, product.getOption("Black").token!!)
        brandUser.deleteProductOption(product.token!!, product.getOption("Dark Gray").token!!)
        assertThatThrownBy {
            brandUser.deleteProductOption(product.token!!, product.getOption("Light Gray").token!!)
        }.isBadRequest("${product.token} has no non-DELETED options!")
        assertThat(TestErrorAppender.takeLastMessageContaining("${product.token} has no non-DELETED options!")).isNotNull()

        brandUser.deleteProduct(product.token!!)
        with(brandUser.allProducts.single()) {
            options[0].assertLifecycleState(SOFT_DELETED)
            options[1].assertLifecycleState(SOFT_DELETED)
            options[2].assertLifecycleState(SOFT_DELETED)
            assertLifecycleState(SOFT_DELETED)
        }
    }

    @Test
    fun `set maker best seller`() {
        val product = productBuilderProvider.get()
            .build(brand)
            .copy(makerBestSeller = true)

        val response = brandUser.updateProduct(product)
        assertThat(response.product!!.makerBestSeller).isTrue()
    }

    @Test
    fun `product option does not have duplicate images`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setImages(listOf(Image(url = "https://cdn.faire.com/prepack-image.jpg", type = Image.Type.HERO)))
            }
            .setPackName("prepack")
            .setSizeVariations(
                mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1),
            )
            .build(brandUser)

        with(collection) {
            assertThat(products.single().token).isEqualTo(product.token)
            assertThat(items).hasSize(4)
            assertThat(items.map { it.productOptionName }).isEqualTo(listOf("S", "M", "L", "XL"))
            assertThat(items).allMatch { it.image!!.url.equals("https://cdn.faire.com/prepack-image.jpg") }
        }
        with(retailerUser.getProduct(product.token!!).options.single()) {
            assertThat(images.single().url!!).isEqualTo("https://cdn.faire.com/prepack-image.jpg")
            assertThat(token).isEqualTo(collection.token)
        }
    }

    @Test
    fun `create product with images`() {
        var product = productBuilderProvider.get()
            .setImages(
                listOf(
                    Image(
                        url = "https://example.com/i.jpg",
                        type = Image.Type.PACKAGING,
                        height = 200L,
                        width = 200L,
                    ),
                ),
            )
            .build(brandBuilderProvider.get().build())

        assertThat(product.images[0].type).isEqualTo(Image.Type.PACKAGING)
        assertProductTaxonomyTypeStatus(product.token!!, SPECIFIED_BY_BRAND)

        product = productBuilderProvider.get().setImages(
            listOf(
                Image(
                    url = "https://example.com/i1.jpg",
                    height = 200L,
                    width = 200L,
                    type = Image.Type.HERO,
                ),
            ),
        )
            .build(brandBuilderProvider.get().build())

        assertProductTaxonomyTypeStatus(product.token!!, SPECIFIED_BY_BRAND)
    }

    @Test
    fun `create product with existing image does not reuse image`() {
        val productImageToken = "i_product"
        internalImageServiceApi.addFakeImages(productImageToken)

        val product = productBuilderProvider.get()
            .setImages(listOf(Image(token = productImageToken, url = "https://example.org/i.jpg")))
            .build(brandBuilderProvider.get().build())

        assertThat(product.images[0].token).isNotEqualTo(productImageToken)
    }

    @Test
    fun `product can have at most one hero image`() {
        val product = productBuilderProvider.get().setImages(
            listOf(
                Image(
                    url = "https://example.com/i.jpg",
                    type = Image.Type.HERO,
                    height = 200L,
                    width = 200L,
                ),
            ),
        )
            .build(brandBuilderProvider.get().build())

        assertThat(product.images[0].type).isEqualTo(Image.Type.HERO)

        val badProductName = "bad product name"
        assertThatThrownBy {
            productBuilderProvider.get()
                .setName(badProductName)
                .setImages(
                    listOf(
                        Image(
                            url = "https://example.com/i.jpg",
                            type = Image.Type.HERO,
                            height = 200L,
                            width = 200L,
                        ),
                        Image(
                            url = "https://example.com/j.jpg",
                            type = Image.Type.HERO,
                            height = 200L,
                            width = 200L,
                        ),
                    ),
                )
                .build(brandBuilderProvider.get().build())
        }
            .isBadRequest()
            .hasMessageFindingMatch(
                // TODO (FD-248631): Only match the product name
                "'($badProductName|p_.+)'",
            )
    }

    @Test
    fun `validate product price`() {
        settingsMutator.writeSingleValue(ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO, 1.5)
        settingsMutator.writeSingleValue(ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO, 8.0)

        assertThatThrownBy {
            productBuilderProvider.get()
                .setProductAndOptionPrice(
                    wholesalePriceUsdCents = 1000_00L,
                    retailPriceUsdCents = 2001_00L,
                )
                .build(brandBuilderProvider.get().build())
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED)
            .hasLocalizedMessage(
                LocalizedMessage(
                    localizationKey = "product.validation.retail_price_exceeds_maximum_price",
                    "$500",
                ),
            )

        assertThatThrownBy {
            productBuilderProvider.get()
                .setProductAndOptionPrice(
                    wholesalePriceUsdCents = 5_00L,
                    retailPriceUsdCents = 100_00L,
                )
                .build(brandBuilderProvider.get().build())
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(
            ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
        ).hasLocalizedMessage(
            LocalizedMessage(
                localizationKey = "product.validation.retail_price_needs_to_be_between_wholesale_multiple",
                "$100",
                1.5,
                8.0,
                "$5",
            ),
        )

        // Option price should take precedence
        val badPricingOption = ProductOption(
            variations = listOf(ProductVariation("val", "4")),
            active = true,
            wholesalePriceCents = 100_00L,
            retailPriceCents = 105_00L,
        )

        assertThatThrownBy {
            productBuilderProvider.get()
                .setPricesByWholesale(100_00L)
                .setName("Product")
                .addProductOptions(badPricingOption)
                .build(brandBuilderProvider.get().build())
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(
            ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
        ).hasLocalizedMessage(
            LocalizedMessage(
                localizationKey = "product.validation.retail_price_needs_to_be_between_wholesale_multiple",
                "$105",
                1.5,
                8.0,
                "$100",
            ),
        )
    }

    @Test
    fun `validate product variation map for duplicate options`() {
        val brand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            productBuilderProvider.get()
                .addProductOptions(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "Blue")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "Green")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "Blue")),
                    ),
                )
                .build(brand)
        }.isBadRequest("Multiple options with variations Color = Blue")
    }

    @Test
    fun `validate product variation map for empty variation names`() {
        val brand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            productBuilderProvider.get()
                .addProductOptions(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "", value_ = "Blue")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "", value_ = "Green")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "", value_ = "Blue")),
                    ),
                )
                .build(brand)
        }.isBadRequest("No variation name specified")
    }

    @Test
    fun `validate product variation map for empty variation values`() {
        val brand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            productBuilderProvider.get()
                .addProductOptions(
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(name = "Color", value_ = "")),
                    ),
                )
                .build(brand)
        }.isBadRequest("No variation value specified")
    }

    @Test
    fun `validate product variation map for empty variation values when some variation has values`() {
        val brand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            productBuilderProvider.get()
                .addProductOptions(
                    ProductOption(
                        variations = listOf(
                            ProductVariation(name = "Color", value_ = ""),
                            ProductVariation(name = "Size", value_ = "1X"),
                        ),
                    ),
                    ProductOption(
                        variations = listOf(
                            ProductVariation(name = "Color", value_ = ""),
                            ProductVariation(name = "Size", value_ = "2X"),
                        ),
                    ),
                    ProductOption(
                        variations = listOf(
                            ProductVariation(name = "Color", value_ = ""),
                            ProductVariation(name = "Size", value_ = "3X"),
                        ),
                    ),
                )
                .build(brand)
        }
            .isInstanceOf<ProductValidationException>()
            .hasMessageContaining("Product cannot have a variation with a blank value")
    }

    @Test
    fun `validate tariff code`() {
        // creating new option with invalid tariff code
        val badTariffOption1 = ProductOption(
            tariffCode = "1234ab",
        )

        assertThatThrownBy {
            brandUser.updateProduct(
                productBuilderProvider.get()
                    .addProductOptions(badTariffOption1)
                    .build(brand),
            )
        }.isUnwrappedTypedServiceException<ProductValidationException, _>(ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID)
            .hasLocalizedMessage(LocalizedMessage("product_option.validation.tariff_code_invalid"))

        // create option with valid tariff
        val validTariffOption = ProductOption(
            tariffCode = "12.34.56",
        )

        val validProduct = productBuilderProvider.get()
            .addProductOptions(validTariffOption)
            .build(brand)

        assertThatCode {
            brandUser.updateProduct(validProduct)
        }.doesNotThrowAnyException()

        // only keeps the digits of the tariff code
        assertThat(validProduct.options.single().tariffCode).isEqualTo("123456")

        // updating existing option with invalid tariff code
        assertThatThrownBy {
            val updatedProduct = validProduct.copy(
                options = listOf(
                    validProduct.options.single().copy(tariffCode = "4567"),
                ),
            )
            brandUser.updateProduct(updatedProduct)
        }.isServiceException(ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID)
            .hasLocalizedMessageContaining("Please enter a valid HS6 Tariff Code.")

        // updating existing option with too long tariff code
        val thirtyThreeDigitTariffCode = "123456789012345678901234567890123"
        assertThatThrownBy {
            val updatedProduct = validProduct.copy(
                options = listOf(
                    validProduct.options.single().copy(tariffCode = thirtyThreeDigitTariffCode),
                ),
            )
            brandUser.updateProduct(updatedProduct)
        }.isServiceException(ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG)
            .hasLocalizedMessageContaining(
                "Tariff code $thirtyThreeDigitTariffCode is too long, must be 32 characters or less",
            )

        // updating existing option with valid tariff code
        val updatedProduct = validProduct.copy(
            options = listOf(
                validProduct.options.single().copy(tariffCode = "456789"),
            ),
        )

        assertThatCode {
            brandUser.updateProduct(updatedProduct)
        }.doesNotThrowAnyException()

        assertThat(updatedProduct.options.single().tariffCode).isEqualTo("456789")
    }

    @Test
    fun `delete product`() {
        val product = productBuilderProvider.get().build(brand)
        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isInstanceOf<ApiException>()
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `delete all products for brand`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)
        val brandToken = brand.token.id

        adminUser.deleteAllProductsForBrand(brandToken)
        assertThat(TestWarningAppender.takeLastMessage()).isEqualTo("Deleted 2 products for brand $brandToken")
        assertThatThrownBy {
            brandUser.getProduct(product1.token!!)
        }.isNotFound()

        assertThatThrownBy {
            brandUser.getProduct(product2.token!!)
        }.isNotFound()

        val product4 = productBuilderProvider.get().build(brand)
        adminUser.deleteAllProductsForBrand(brandToken)
        // only the newly-created product is deleted and the previously-deleted products aren't processed again
        assertThat(TestWarningAppender.takeLastMessage()).isEqualTo("Deleted 1 product for brand $brandToken")
        assertThatThrownBy {
            brandUser.getProduct(product4.token!!)
        }.isNotFound()
    }

    @Test
    fun `delete product option via post`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "blue")
            .addProductOptionVariant("Color", "red")
            .build(brand)

        // Delete the blue option
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.blueOption().copy(lifecycleState = SOFT_DELETED),
                    product.redOption(),
                ),
            ),
        )

        val updatedProduct = brandUser.getProduct(product.token!!)
        assertThat(updatedProduct.options).hasSize(1)
    }

    @Test
    fun `product variations can be set on creation`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "small"),
                    ProductVariation("size", "medium"),
                    ProductVariation("size", "large"),
                ),
            )
            .build(brand)

        for (option in product.options) {
            assertThat(option.variations).hasSize(2)
            assertThat(option.variations).anyMatch { it.name == "color" }
            assertThat(option.variations).anyMatch { it.name == "size" }
        }
    }

    @Test
    fun `stocking product option reactivates product option`() {
        val backorderedDate = clock.currentDateTime().plusDays(1).millis
        val option = ProductOption(
            variations = listOf(ProductVariation("val", INACTIVE_OPTION_STRING)),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderedDate,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(option)
            .build(brand)

        product.options.single().assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
        )

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                lifecycleState = PUBLISHED,
                options = listOf(
                    product.options.single().copy(
                        lifecycleState = PUBLISHED,
                        state = null,
                    ),
                ),
            ),
        ).product!!

        updatedProduct.options.single().assertLifecycleState(PUBLISHED)
        assertThat(updatedProduct.variationMap!!.entries.single().type).isEqualTo(ProductVariationType.CUSTOM)
    }

    @Test
    fun `conflicting backorder states when creating products`() {
        val backorderedUntilDate = clock.currentDateTime().plusDays(1).millis
        val backorderedOption = ProductOption(
            variations = listOf(ProductVariation("val", BACKORDERED_OPTION_STRING)),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderedUntilDate,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .setProductOptions(listOf(backorderedOption))
            .build(brand)

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedUntilDate)
        product.options.single().assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedUntilDate,
        )
    }

    @Test
    fun `conflicting backorder states when updating backorder dates`() {
        val originalBackorderUntilMillis = clock.currentDateTime().plusDays(1).millis
        var product = productBuilderProvider.get()
            .setName("Product")
            .setBackorderedUntilDate(originalBackorderUntilMillis)
            .build(brand)

        product.assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = originalBackorderUntilMillis,
        )

        val newBackorderedUntilMillis = originalBackorderUntilMillis + 60_000L
        product = brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.options.single().copy(
                        state = SALES_PAUSED,
                        lifecycleState = PUBLISHED,
                        backorderedUntilDate = newBackorderedUntilMillis,
                    ),
                ),
            ),
        ).product!!

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = newBackorderedUntilMillis)
        product.options.single().assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = newBackorderedUntilMillis,
        )
    }

    @Test
    fun `product option backorder swap`() {
        val backorderedDate = clock.currentDateTime().plusDays(1).millis
        val activeProductOption = ProductOption(
            variations = listOf(ProductVariation("val", ACTIVE_OPTION_STRING)),
            lifecycleState = UNPUBLISHED,
        )

        val backorderedProductOption = ProductOption(
            variations = listOf(ProductVariation("val", BACKORDERED_OPTION_STRING)),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderedDate,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .setLifecycleState(PUBLISHED)
            .addProductOptions(activeProductOption, backorderedProductOption)
            .build(brand)

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDate)

        val optionsByVariation = product.options.associateBy { it.variations.single().value_ }

        val updatedProduct = brandUser.updateProduct(
            product = product.copy(
                backorderedUntilDate = null,
                options = listOf(
                    optionsByVariation.getValue(ACTIVE_OPTION_STRING).copy(
                        state = SALES_PAUSED,
                        lifecycleState = PUBLISHED,
                        backorderedUntilDate = backorderedDate,
                    ),
                    optionsByVariation.getValue(BACKORDERED_OPTION_STRING).copy(lifecycleState = UNPUBLISHED),
                ),
            ),
        ).product!!

        updatedProduct.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDate)
        updatedProduct.getOption(ACTIVE_OPTION_STRING)
            .assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDate)

        updatedProduct.getOption(BACKORDERED_OPTION_STRING).assertLifecycleState(UNPUBLISHED)
    }

    @Test
    fun `do not push back option backorders if product backorder date not changed`() {
        val originalBackorderedUntilDate = clock.currentDateTime().plusDays(1).millis
        val option1 = ProductOption(
            variations = listOf(ProductVariation("val", "1")),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = originalBackorderedUntilDate,
        )

        val option2 = ProductOption(
            variations = listOf(ProductVariation("val", "2")),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = originalBackorderedUntilDate,
        )

        val productToUpdate = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(option1, option2)
            .setBackorderedUntilDate(originalBackorderedUntilDate)
            .build(brand)

        productToUpdate.assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = originalBackorderedUntilDate,
        )

        val newBackorderedUntilDate = clock.currentDateTime().plusHours(1).millis
        val product = brandUser.updateProduct(
            productToUpdate.copy(
                options = listOf(
                    productToUpdate.getOption("2").copy(
                        state = SALES_PAUSED,
                        lifecycleState = PUBLISHED,
                        backorderedUntilDate = newBackorderedUntilDate,
                    ),
                ),
            ),
        ).product!!

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = newBackorderedUntilDate)
        product.getOption("1")
            .assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = originalBackorderedUntilDate)
        product.getOption("2")
            .assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = newBackorderedUntilDate)
    }

    @Test
    fun `activate product at same time as product option`() {
        val option1 = ProductOption(
            variations = listOf(ProductVariation("val", "Option 1")),
            lifecycleState = UNPUBLISHED,
        )

        val option2 = ProductOption(
            variations = listOf(ProductVariation("val", "Option 2")),
            lifecycleState = UNPUBLISHED,
        )

        var product = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(option1, option2)
            .build(brand)

        product.assertLifecycleState(UNPUBLISHED)

        product = brandUser.updateProduct(
            product.copy(
                lifecycleState = PUBLISHED,
                options = listOf(
                    product.getOption("Option 1"),
                    product.getOption("Option 2").copy(lifecycleState = PUBLISHED),
                ),
            ),
        ).product!!

        product.assertLifecycleState(PUBLISHED)
    }

    @Test
    fun `can discontinue product with active and backordered options while creating`() {
        val backorderedDate = clock.currentDateTime().plusHours(1).millis
        val activeOption = ProductOption(
            variations = listOf(ProductVariation("val", ACTIVE_OPTION_STRING)),
        )

        val backorderedOption = ProductOption(
            variations = listOf(ProductVariation("val", BACKORDERED_OPTION_STRING)),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderedDate,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .setLifecycleState(UNPUBLISHED)
            .addProductOptions(activeOption, backorderedOption)
            .build(brand)

        product.assertLifecycleState(UNPUBLISHED)
        product.options.single { it.name == ACTIVE_OPTION_STRING }.assertLifecycleState(PUBLISHED)
        product.options.single { it.name == BACKORDERED_OPTION_STRING }
            .assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDate)
    }

    @Test
    fun `can discontinue product with active and backordered options while updating`() {
        val activeOption = ProductOption(
            variations = listOf(ProductVariation("val", ACTIVE_OPTION_STRING)),
            lifecycleState = PUBLISHED,
        )

        val backorderedOption = ProductOption(
            variations = listOf(ProductVariation("val", BACKORDERED_OPTION_STRING)),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = clock.currentDateTime().plusHours(1).millis,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(activeOption, backorderedOption)
            .build(brand)

        product.assertLifecycleState(PUBLISHED)

        val updatedProduct = brandUser.updateProduct(
            product.withoutLegacySaleStateFields().copy(lifecycleState = UNPUBLISHED),
        ).product!!

        updatedProduct.assertLifecycleState(UNPUBLISHED)
    }

    @Test
    fun `style groups`() {
        val productWithoutOptions = productBuilderProvider.get().build(brand)
        assertThat(productWithoutOptions.styleGroups).isEmpty()

        val singleVariantProductWithoutSize = productBuilderProvider.get()
            .addVariations("color", "white", "gold")
            .build(brand)

        assertThat(singleVariantProductWithoutSize.styleGroups).isEmpty()

        val singleVariantProductWithSize = productBuilderProvider.get()
            .addVariations("Size", "small", "large")
            .build(brand)

        with(singleVariantProductWithSize) {
            assertThat(styleGroups).hasSize(1)
            val styleDetails = styleGroups.getValue("")
            assertStyleGroupEntry(
                styleGroupEntry = styleDetails,
                orderedOptionNames = listOf("small", "large"),
                sellingMethod = Product.SellingMethod.CASE,
                styleVariationNames = listOf(),
                styleVariationValues = listOf(),
            )
        }

        // the styleGroup optionTokens need to only contain tokens that product.options has. For retailers, we filter out
        // options which cannot be purchased, check that those options' tokens are filtered from styleGroups
        val notForSaleOption = singleVariantProductWithSize.getOption("small").copy(lifecycleState = UNPUBLISHED)
        brandUser.updateProduct(
            singleVariantProductWithSize.copy(
                options = listOf(notForSaleOption) + singleVariantProductWithSize.getOption("large"),
            ),
        )

        val productViewedAsRetailer = retailerUser.getProductByToken(singleVariantProductWithSize.token!!)

        val forSaleOptionToken = singleVariantProductWithSize.getOption("large").token
        assertThat(productViewedAsRetailer.options.map { it.token }).containsExactly(forSaleOptionToken)
        assertThat(productViewedAsRetailer.styleGroups.flatMap { it.value.optionTokens })
            .containsExactly(forSaleOptionToken)

        val doubleVariantProductWithSize = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "green"),
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "0"),
                    ProductVariation("size", "2"),
                    ProductVariation("size", "4"),
                ),
            )
            .build(brand)

        assertThat(doubleVariantProductWithSize.styleGroups).hasSize(3)
        val redStyle = doubleVariantProductWithSize.styleGroups.getValue("red")
        doubleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = redStyle,
            orderedOptionNames = listOf("red / 0", "red / 2", "red / 4"),
            sellingMethod = Product.SellingMethod.CASE,
            styleVariationNames = listOf("color"),
            styleVariationValues = listOf("red"),
        )

        val greenStyle = doubleVariantProductWithSize.styleGroups.getValue("green")
        doubleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = greenStyle,
            orderedOptionNames = listOf("green / 0", "green / 2", "green / 4"),
            sellingMethod = Product.SellingMethod.CASE,
            styleVariationNames = listOf("color"),
            styleVariationValues = listOf("green"),
        )

        val blueStyle = doubleVariantProductWithSize.styleGroups.getValue("blue")
        doubleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = blueStyle,
            orderedOptionNames = listOf("blue / 0", "blue / 2", "blue / 4"),
            sellingMethod = Product.SellingMethod.CASE,
            styleVariationNames = listOf("color"),
            styleVariationValues = listOf("blue"),
        )

        val tripleVariantProductWithSize = productBuilderProvider.get()
            .setPerStyleMinOrderQuantity(12L)
            .setUnitMultiplier(1L)
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "green"),
                    ProductVariation("ink color", "silver"),
                    ProductVariation("ink color", "gold"),
                    ProductVariation("Size", "small"),
                    ProductVariation("Size", "medium"),
                    ProductVariation("Size", "large"),
                    ProductVariation("Size", "x-large"),
                ),
            )
            .build(brand)

        assertThat(tripleVariantProductWithSize.styleGroups).hasSize(4)
        val redSilverStyle = tripleVariantProductWithSize.styleGroups.getValue("red, silver")
        tripleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = redSilverStyle,
            orderedOptionNames = listOf(
                "red / silver / small",
                "red / silver / medium",
                "red / silver / large",
                "red / silver / x-large",
            ),
            sellingMethod = Product.SellingMethod.PER_STYLE_MOQ,
            styleVariationNames = listOf("color", "ink color"),
            styleVariationValues = listOf("red", "silver"),
        )

        val greenSilverStyle = tripleVariantProductWithSize.styleGroups.getValue("green, silver")
        tripleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = greenSilverStyle,
            orderedOptionNames = listOf(
                "green / silver / small",
                "green / silver / medium",
                "green / silver / large",
                "green / silver / x-large",
            ),
            sellingMethod = Product.SellingMethod.PER_STYLE_MOQ,
            styleVariationNames = listOf("color", "ink color"),
            styleVariationValues = listOf("green", "silver"),
        )

        val redGoldStyle = tripleVariantProductWithSize.styleGroups.getValue("red, gold")
        tripleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = redGoldStyle,
            orderedOptionNames = listOf(
                "red / gold / small",
                "red / gold / medium",
                "red / gold / large",
                "red / gold / x-large",
            ),
            sellingMethod = Product.SellingMethod.PER_STYLE_MOQ,
            styleVariationNames = listOf("color", "ink color"),
            styleVariationValues = listOf("red", "gold"),
        )

        val greenGoldStyle = tripleVariantProductWithSize.styleGroups.getValue("green, gold")
        tripleVariantProductWithSize.assertStyleGroupEntry(
            styleGroupEntry = greenGoldStyle,
            orderedOptionNames = listOf(
                "green / gold / small",
                "green / gold / medium",
                "green / gold / large",
                "green / gold / x-large",
            ),
            sellingMethod = Product.SellingMethod.PER_STYLE_MOQ,
            styleVariationNames = listOf("color", "ink color"),
            styleVariationValues = listOf("green", "gold"),
        )
    }

    @Test
    fun `cannot delete product that exists in invoice`() {
        val product = productBuilderProvider.get().build(brand)

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)

        val invoiceToken = brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer()
        assertThatThrownBy { brandUser.deleteProduct(product.token!!) }
            .isServiceException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES)
            .hasLocalizedMessageContaining("This item cannot be deleted due to invoices #$invoiceToken.")

        // Ensure that product can be deleted when quantity is 0
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), quantity = 0L)
        brandUser.deleteProduct(product.token!!)
    }

    @Test
    fun `can delete product that exists in declined invoice`() {
        val product = productBuilderProvider.get().build(brand)

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)
        brandUser.sendDraftOrder(brandInvoice.token!!)
        retailerUser.rejectDraftOrder(brandInvoice.token!!)
        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()
    }

    @Test
    fun `can delete product that exists in accepted invoice without order linked`() {
        val product = productBuilderProvider.get().build(brand)

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)
        brandUser.sendDraftOrder(brandInvoice.token!!)
        // Simulate a rare case where a brand invoice is created without an order token
        retailerUser.confirmDraftOrder(brandInvoice.token!!, createOrder = false)
        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()
    }

    @Test
    fun `can delete product that exists in pending invoice when deletion toggle is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817, true)
        val product = productBuilderProvider.get().build(brand)

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)

        brandUser.deleteProduct(product.token!!)

        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()
    }

    @Test
    fun `can delete product option that exists in pending invoice when deletion toggle is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_DELETE_PRODUCT_ON_OPEN_INVOICE_260817, true)
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)

        val productOptionToDelete = product.getOption("1")

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, productOptionToDelete, 10)

        brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)

        val updatedProduct = brandUser.getProduct(product.token!!)
        assertThat(updatedProduct.options.map { it.token }).doesNotContain(productOptionToDelete.token)
    }

    @Test
    fun `can't convert non-preorder product to preorder product if it's for unconfirmed invoices - preorder options`() {
        settingsMutator.writeSingleValue(PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610, false)
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "S")),
                orderabilityType = IMMEDIATE,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(1),
                expectedShipWindowDays = 30,
            )
            .build(brand)

        val preorderOption = product.options.single { it.orderabilityType == PREORDER }
        val immediateOption = product.options.single { it.orderabilityType == IMMEDIATE }

        val invoiceTokens = ArrayList<String>()
        var brandInvoice: BrandInvoice
        for (i in 0 until MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS + 1) {
            brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
            brandUser.updateBrandInvoice(brandInvoice, preorderOption, 10)
            invoiceTokens.add(brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer())
            if (i == 0) {
                // Declining one of the invoices, but other invoices are active
                brandUser.sendDraftOrder(brandInvoice.token!!)
                retailerUser.rejectDraftOrder(brandInvoice.token!!)
            }
        }

        val updateProductOptionOrderability = product.copy(
            options = listOf(
                immediateOption,
                preorderOption.copy(
                    // preorder option
                    orderabilityType = IMMEDIATE,
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                ),
            ),
        )

        val updateProductOptionShipWindow = product.copy(
            options = listOf(
                immediateOption,
                preorderOption.copy(
                    // preorder option
                    expectedShipWindowDays = 10,
                ),
            ),
        )

        val assertUpdateProductError: (Product) -> Unit = { updateProduct ->
            try {
                val updatedProductResponse = brandUser.updateProduct(updateProduct)
                assertThat(updatedProductResponse.product!!.preorderable).isTrue()

                failBecauseExceptionWasNotThrown(ApiException::class.java)
            } catch (e: ApiException) {
                assertThat(e).hasMessageContaining("Product preorder details cannot be changed due to unconfirmed invoices")
                var tokensContained = 0
                for (token in invoiceTokens) {
                    if (e.message!!.contains(token)) tokensContained++
                }
                assertThat(tokensContained).isEqualTo(MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS)
            }
        }

        assertUpdateProductError(updateProductOptionShipWindow)
        assertUpdateProductError(updateProductOptionOrderability)
    }

    @Test
    fun `can convert non-preorder product to preorder product if it's for declined invoices - preorder options`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "S")),
                orderabilityType = IMMEDIATE,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(1),
                expectedShipWindowDays = 30,
            )
            .build(brand)

        val preorderOption = product.options.single { it.orderabilityType == PREORDER }
        val immediateOption = product.options.single { it.orderabilityType == IMMEDIATE }

        val invoiceTokens = ArrayList<String>()
        var brandInvoice: BrandInvoice
        for (i in 0 until MAX_INVOICES_TO_DISPLAY_WHEN_MODIFYING_PREORDER_DETAILS + 1) {
            brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
            brandUser.updateBrandInvoice(brandInvoice, preorderOption, 10)
            invoiceTokens.add(brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer())
            brandUser.sendDraftOrder(brandInvoice.token!!)
            retailerUser.rejectDraftOrder(brandInvoice.token!!)
        }

        val updateProductOptionOrderability = product.copy(
            options = listOf(
                immediateOption,
                preorderOption.copy(
                    // preorder option
                    orderabilityType = IMMEDIATE,
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                ),
            ),
        )

        val updateProductOptionShipWindow = product.copy(
            options = listOf(
                immediateOption,
                preorderOption.copy(
                    // preorder option
                    expectedShipWindowDays = 10,
                ),
            ),
        )

        val updatedProductResponse1 = brandUser.updateProduct(updateProductOptionShipWindow)
        assertThat(updatedProductResponse1.product!!.preorderable).isTrue()
        val updatedProductResponse2 = brandUser.updateProduct(updateProductOptionOrderability)
        assertThat(updatedProductResponse2.product!!.preorderable).isFalse()
    }

    @Test
    fun `cannot modify ship window of preorder product if it belongs to invoice without order -- preorder options`() {
        settingsMutator.writeSingleValue(PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610, false)
        val preorderProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(1),
                expectedShipWindowDays = 30,
            )
            .build(brand)

        val preorderOption = preorderProduct.options.single()
        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, preorderOption, 10)

        val invoiceToken = brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer()

        val updatedProduct = preorderProduct.copy(
            options = listOf(
                preorderOption.copy(
                    expectedShipDate = clock.currentDateTime().plusDays(2).millis,
                    expectedShipWindowDays = 5,
                ),
            ),
        )

        // can not change the ship window of this product option
        assertThatThrownBy {
            brandUser.updateProduct(updatedProduct)
        }.isForbidden("Product preorder details cannot be changed due to unconfirmed invoice #$invoiceToken.")

        // Ensure that ship window can be modified when quantity is 0
        brandUser.updateBrandInvoice(brandInvoice, preorderOption, quantity = 0L)
        brandUser.updateProduct(updatedProduct)
    }

    @Test
    fun `can modify ship window of preorder product when the invoice is accepted -- preorder option`() {
        settingsMutator.writeSingleValue(PreorderSettings.DISABLE_PREORDER_DRAFT_ORDER_VALIDATION_260610, false)
        val preorderProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(1),
                expectedShipWindowDays = 30,
            )
            .build(brand)

        val preorderOption = preorderProduct.options.single()
        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, preorderOption, 10)

        val invoiceToken = brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer()

        val updatedProduct = preorderProduct.copy(
            options = listOf(
                preorderOption.copy(
                    expectedShipDate = clock.currentDateTime().plusDays(2).millis,
                    expectedShipWindowDays = 5,
                ),
            ),
        )

        // can not change the ship window yet
        assertThatThrownBy {
            brandUser.updateProduct(updatedProduct)
        }.isForbidden("Product preorder details cannot be changed due to unconfirmed invoice #$invoiceToken.")

        brandUser.sendDraftOrder(brandInvoice.token!!)
        retailerUser.confirmDraftOrder(brandInvoice.token!!)

        // can change ship window once invoice is accepted
        brandUser.updateProduct(updatedProduct)
    }

    @Test
    fun `can delete product that exists in trade show invoice with brand order`() {
        val retailer = brandUser.createTradeShowGuestRetailer("store", "sales@store.com")
        val product = productBuilderProvider.get().build(brand)

        val brandInvoice = brandUser.createTradeShowInvoice(retailer)

        val invoiceToken = brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer()
        brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 1)
        assertThatThrownBy {
            brandUser.deleteProduct(product.token!!)
        }.isServiceException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES)
            .hasLocalizedMessageContaining("This item cannot be deleted due to invoices #$invoiceToken.")

        // Finish syncing the tradeshow invoice so we create an order.  Once there's an order, we can delete the products.
        brandUser.finishSyncingTradeShowInvoice(brandInvoice)

        brandUser.deleteProduct(product.token!!)
        assertThatThrownBy {
            brandUser.getProduct(product.token!!)
        }.isNotFound()
    }

    @Test
    fun `cannot delete product that exists in many invoices`() {
        val product = productBuilderProvider.get().build(brand)

        val brandInvoices = ArrayList<BrandInvoice>()
        var brandInvoice: BrandInvoice
        for (i in 0 until MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS + 1) {
            brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
            brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)
            brandInvoices.add(brandInvoice)
        }

        val invoiceTokens = brandInvoices.map { invoice ->
            Token.of<BRAND_INVOICE>(invoice.token!!, BRAND_INVOICE).forCustomer()
        }

        assertThatThrownBy { brandUser.deleteProduct(product.token!!) }
            .isServiceException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY)
            .satisfies { throwable ->
                val endpointExceptionWrapper = throwable as EndpointExceptionWrapper
                val apiError = endpointExceptionWrapper.response.entity as ApiError
                var tokensContained = 0
                for (token in invoiceTokens) {
                    if (apiError.localizedMessage!!.contains(token)) {
                        tokensContained++
                    }
                }
                assertThat(tokensContained).isEqualTo(MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS)
            }
    }

    @Test
    fun `cannot delete product option that exists in invoice`() {
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)

        val productOptionToDelete = product.getOption("1")

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, productOptionToDelete, 10)

        val invoiceToken = brandInvoice.token!!.toToken<BRAND_INVOICE>().forCustomer()
        assertThatThrownBy {
            brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)
        }.isServiceException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES)
            .hasLocalizedMessageContaining("This item cannot be deleted due to invoices #$invoiceToken.")

        // Ensure that we can delete a product option with quantity 0
        brandUser.updateBrandInvoice(brandInvoice, productOptionToDelete, quantity = 0L)
        brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)
    }

    @Test
    fun `can delete product option that exists in declined invoice`() {
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)

        val productOptionToDelete = product.getOption("1")

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        brandUser.updateBrandInvoice(brandInvoice, productOptionToDelete, 10)
        brandUser.sendDraftOrder(brandInvoice.token!!)
        retailerUser.rejectDraftOrder(brandInvoice.token!!)

        brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)
    }

    @Test
    fun `can delete product option that is not part of any invoice`() {
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)

        val productOptionToDelete = product.getOption("2")

        val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
        // Operation below adds first option to the invoice
        brandUser.updateBrandInvoice(brandInvoice, product.getOption("1"), 10)

        brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)
    }

    @Test
    fun `can delete product option that exists in confirmed invoice`() {
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")), "red")
            .addProductOption(listOf(ProductVariation("Color", "Periwinkle")), "periwinkle")
            .build(brand)

        val productOption = product.getOption("Red")

        val createCustomerResponse = brandUser.createInvoiceCustomer()
        val draftOrder = brandUser.createDraftOrder(
            retailerToken = createCustomerResponse.customer!!.retailerToken!!,
            productOptionQuantities = mapOf(productOption to 1L),
        )

        brandUser.sendDraftOrder(draftOrder)
        retailerUser.confirmDraftOrder(draftOrder.brandInvoiceToken!!)
        brandUser.deleteProductOption(product.token!!, productOption.token!!)

        val updatedProduct = retailerUser.getProductByToken(product.token!!)
        assertThat(updatedProduct.options).hasSize(product.options.size - 1)
        assertThat(updatedProduct.options.map { it.token }).doesNotContain(productOption.token)
    }

    @Test
    fun `cannot delete product option with stock at the Faire location`() {
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)
        val productOptionToDelete = product.getOption("1")

        setFaireLocationOnHand(product, productOptionToDelete, 5L)

        assertThatThrownBy {
            brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)
        }.isServiceException(ProductDeletionException.Type.CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY)
            .hasLocalizedMessageContaining(FBF_INVENTORY_DELETION_ERROR)
    }

    @Test
    fun `can delete product option with stock only at the brand location`() {
        val product = productBuilderProvider.get()
            .addVariations("variation", "1", "2")
            .build(brand)
        val productOptionToDelete = product.getOption("1")

        brandUser.updateOnHandInventories(mapOf(productOptionToDelete.token!! to 5L))
        setFaireLocationOnHand(product, productOptionToDelete, 0L)

        brandUser.deleteProductOption(product.token!!, productOptionToDelete.token!!)

        val updatedProduct = brandUser.getProduct(product.token!!)
        assertThat(updatedProduct.options.map { it.token }).doesNotContain(productOptionToDelete.token)
    }

    @Test
    fun `cannot delete product with stock at the Faire location`() {
        val product = productBuilderProvider.get().build(brand)
        val productOption = product.options.single()

        setFaireLocationOnHand(product, productOption, 5L)

        assertThatThrownBy { brandUser.deleteProduct(product.token!!) }
            .isServiceException(ProductDeletionException.Type.CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY)
            .hasLocalizedMessageContaining(FBF_INVENTORY_DELETION_ERROR)
    }

    @Test
    fun `can delete product with zero stock at the Faire location`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!

        setFaireLocationOnHand(product, product.options.single(), onHand = 0L)

        brandUser.deleteProduct(productToken)

        assertThat(brandUser.allProducts.single { it.token == productToken }.lifecycleState).isEqualTo(SOFT_DELETED)
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `bulk delete should skip deletion if product is in active draft order`() {
        val products = (1..4).map { productBuilderProvider.get().build(brand) }
        val publishedProducts = searchForProductsFromBrand(brandToken = brand.token.id)

        assertThat(publishedProducts).hasSize(4)
        val createCustomerResponse = brandUser.createInvoiceCustomer()
        val draftOrder = brandUser.createDraftOrder(
            retailerToken = createCustomerResponse.customer!!.retailerToken!!,
            productOptionQuantities = mapOf(products[0].options.first() to 1L),
        )

        val deletedResponse = adminUser.bulkDeleteProducts(
            brand.token.id,
            products.map { it.token!! },
        )

        val invoiceToken = draftOrder.brandInvoiceToken!!.toToken<BRAND_INVOICE>().forCustomer()

        with(deletedResponse) {
            val failure = failures.getValue(products[0].token!!)
            assertThat(failure.serviceErrorCode)
                .isEqualTo("ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES")
            assertThat(failure.localizedMessage)
                .isEqualTo("This item cannot be deleted due to invoices #$invoiceToken.")
            assertThat(errors[products[0].token]).isEqualTo(failure.localizedMessage)
            assertThat(productsUpdated).isEqualTo(3)
        }

        assertThat(
            TestInfoAppender.removeLastMessageContaining(
                "Could not delete product ${products[0].token}: " +
                    "ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES",
            ),
        ).isNotNull()

        val productsAfterDelete = searchForProductsFromBrand(brandToken = brand.token.id)

        assertThat(productsAfterDelete).hasSize(1)
    }

    @Test
    fun `bulk delete reports structured failure for product in many invoices`() {
        val product = productBuilderProvider.get().build(brand)

        repeat(MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS + 1) {
            val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
            brandUser.updateBrandInvoice(brandInvoice, product.options.single(), 10)
        }

        val deletedResponse = adminUser.bulkDeleteProducts(
            brand.token.id,
            listOf(product.token!!),
        )

        with(deletedResponse) {
            val failure = failures.getValue(product.token!!)
            assertThat(failure.serviceErrorCode)
                .isEqualTo("ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY")
            assertThat(errors[product.token]).isEqualTo(failure.localizedMessage)
            assertThat(productsUpdated).isEqualTo(0)
        }
    }

    @Test
    fun `cannot delete product option that exists in many invoices`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "small", "medium")
            .build(brand)

        val optionToDelete = product.getOption("small")

        val brandInvoices = ArrayList<BrandInvoice>()
        for (i in 0 until MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS + 1) {
            val brandInvoice = createBrandInvoice(brandUser, retailerUser.retailerToken)
            brandUser.updateBrandInvoice(brandInvoice, optionToDelete, 10)
            brandInvoices.add(brandInvoice)
        }

        val invoiceTokens = brandInvoices.mapToSet { invoice ->
            Token.of<BRAND_INVOICE>(invoice.token!!, BRAND_INVOICE).forCustomer()
        }

        assertThatThrownBy { brandUser.deleteProduct(product.token!!) }
            .isServiceException(ProductDeletionException.Type.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY)
            .satisfies { throwable ->
                val endpointExceptionWrapper = throwable as EndpointExceptionWrapper
                val apiError = endpointExceptionWrapper.response.entity as ApiError
                var tokensContained = 0
                for (token in invoiceTokens) {
                    if (apiError.localizedMessage!!.contains(token)) {
                        tokensContained++
                    }
                }
                assertThat(tokensContained).isEqualTo(MAX_INVOICES_TO_DISPLAY_WHEN_DELETING_PRODUCTS)
            }
    }

    @Test
    fun `activating a product option on a backordered product activates the product`() {
        val backorderDate = clock.currentDateTime().plusDays(1).millis

        val option1 = ProductOption(
            variations = listOf(ProductVariation("val", "1")),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderDate,
        )

        val option2 = ProductOption(
            variations = listOf(ProductVariation("val", "2")),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderDate,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(option1, option2)
            .setBackorderedUntilDate(backorderDate)
            .build(brand)

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderDate)

        val option1Activated = ProductOption(
            variations = product.getOption("1").variations,
            token = product.getOption("1").token,
            backorderedUntilDate = null,
            wholesalePriceCents = product.getOption("1").findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.amountCents!!,
            retailPriceCents = product.getOption("1").findPrice(ISO3166Alpha3.USA)?.retailPrice?.amountCents!!,
            lifecycleState = PUBLISHED,
        )

        val updatingProductInactiveBackordered = product.copy(
            options = listOf(option1Activated),
            token = product.token,
            backorderedUntilDate = backorderDate,
        )

        val updatedProduct = brandUser.updateProduct(updatingProductInactiveBackordered).product!!
        updatedProduct.assertLifecycleState(PUBLISHED)
        updatedProduct.getOption("1").assertLifecycleState(PUBLISHED)
        updatedProduct.getOption("2").assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderDate,
        )
    }

    @Test
    fun `deactivating the only product option deactivates the product`() {
        val option = ProductOption(
            variations = listOf(ProductVariation("val", "1")),
            lifecycleState = PUBLISHED,
        )

        val product = productBuilderProvider.get()
            .setName("Product")
            .addProductOptions(option)
            .setLifecycleState(PUBLISHED)
            .build(brand)

        val backorderedDate = clock.currentDateTime().plusDays(1).millis
        val optionUpdated = ProductOption(
            variations = listOf(ProductVariation("val", "1")),
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            backorderedUntilDate = backorderedDate,
            token = product.options.single().token,
            retailPriceCents = 1000,
            wholesalePriceCents = 500,
        )

        val updatingProduct = product.copy(
            options = listOf(optionUpdated),
            lifecycleState = PUBLISHED,
            token = product.token,
        )

        val updatedProduct = brandUser.updateProduct(updatingProduct).product!!
        updatedProduct.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDate)
        updatedProduct.options.single().assertLifecycleState(
            PUBLISHED,
            isSalesPaused = true,
            expectedBackorderDate = backorderedDate,
        )
    }

    @Test
    fun `can make a product into a preorder when it belongs in a prepack already`() {
        val prepackProduct = productBuilderProvider.get()
            .addVariations("Size", "S", "L")
            .setPricesByWholesale(40_00L)
            .setPreorderable(false)
            .build(brand)

        val prepackCollection = ProductCollection(
            brandToken = brand.token.id,
            name = "This is a collection",
            description = "Cool!",
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = prepackProduct.getOption("S").token,
                    quantity = 12L,
                    productToken = prepackProduct.token,
                ),
            ),
        )

        brandUser.createOrUpdatePrepack(prepackCollection)
        assertThat(brandUser.getProduct(prepackProduct.token!!).preorderable).isFalse()

        val updatedProduct = prepackProduct.copy(
            name = "Preorder yo",
            preorderable = true,
            expectedShipDate = clock.currentDateTime().plusDays(1).millis,
            options = prepackProduct.options.map { option ->
                option.copy(
                    orderabilityType = PREORDER,
                    expectedShipDate = clock.currentDateTime().plusDays(1).millis,
                )
            },
        )

        brandUser.updateProduct(updatedProduct)
        assertThat(brandUser.getProduct(prepackProduct.token!!).preorderable).isTrue()
    }

    @Test
    fun `product image padding tag gets set from preferences`() {
        val product1 = productBuilderProvider.get().build(brand)
        assertThat(product1.images.single().tags).doesNotContain("cloudinary_crop_pad")

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = "cloudinary_crop_fill"),
        )

        val product2 = productBuilderProvider.get().build(brand)
        assertThat(product2.images.single().tags).contains("cloudinary_crop_fill")
    }

    @Test
    fun `product image padding tag is not set from preferences if a tag already exists`() {
        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = "cloudinary_crop_fill"),
        )

        val product1 = productBuilderProvider.get()
            .setImages(listOf(brandUser.uploadImage().copy(tags = listOf("cloudinary_crop_pad"))))
            .build(brand)
        assertThat(product1.images.single().tags).containsExactly("cloudinary_crop_pad")

        val product2 = productBuilderProvider.get()
            .setImages(listOf(brandUser.uploadImage().copy(tags = listOf("cloudinary_crop_fit"))))
            .build(brand)
        assertThat(product2.images.single().tags).containsExactly("cloudinary_crop_fit")

        val product3 = productBuilderProvider.get()
            .setImages(listOf(brandUser.uploadImage().copy(tags = listOf("cloudinary_crop_fill"))))
            .build(brand)
        assertThat(product3.images.single().tags).containsExactly("cloudinary_crop_fill")
    }

    @Disabled("Re-using image tokens isn't currently supported in catalogs")
    @Test
    fun `brand saving a product with a hero image re-uses the same token`() {
        val image = brandUser.uploadImage()
        val originalImageToken = image.token!!

        val product = productBuilderProvider.get().build(brand)

        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                images = listOf(image.copy(type = Image.Type.HERO)),
            ),
        )

        val updatedProduct = brandUser.allProducts.single()
        assertThat(updatedProduct.images.single().token).isEqualTo(originalImageToken)
    }

    @Disabled("Re-using image tokens isn't currently supported in catalogs")
    @Test
    fun `brand cannot modify another brand's product image using image token`() {
        val originalImageUrl = "http://example.com/hero.jpg"
        val otherImageUrl = "http://example.com/other.jpg"

        val image = brandUser.uploadImage()
        val originalImageToken = image.token!!

        val product = productBuilderProvider.get().build(brand)
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                images = listOf(
                    image.copy(
                        type = Image.Type.HERO,
                        url = originalImageUrl,
                    ),
                ),
            ),
        )

        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUserTester = brandUserTesterFactory.signUp(otherBrand)
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)

        otherBrandUserTester.updateProduct(
            otherBrandProduct.toBrandProductUpdate().copy(
                images = listOf(
                    image.copy(
                        token = originalImageToken,
                        type = Image.Type.HERO,
                        url = otherImageUrl,
                    ),
                ),
            ),
        )

        val originalProductImage = brandUser.allProducts.single().images.single()
        assertThat(originalProductImage.token).isEqualTo(originalImageToken)
        assertThat(originalProductImage.url).isEqualTo(originalImageUrl)

        val otherBrandProductImage = otherBrandUserTester.allProducts.single().images.single()
        assertThat(otherBrandProductImage.token).isNotEqualTo(originalImageToken)
        assertThat(otherBrandProductImage.url).isEqualTo(otherImageUrl)
    }

    @Test
    fun `bulk delete denies invalid requests`() {
        val product = productBuilderProvider.get().build(brand)
        val secondBrand = brandBuilderProvider.get().build()
        val secondProduct = productBuilderProvider.get().build(secondBrand)

        assertThatThrownBy {
            adminUser.bulkDeleteProducts(
                brandToken = brand.token.id,
                productTokens = listOf(),
            )
        }.isBadRequest("Must provide product tokens")

        assertThatThrownBy {
            adminUser.bulkDeleteProducts(
                brandToken = brand.token.id,
                productTokens = listOf(product.token!!, secondProduct.token!!),
            )
        }.isUnauthorized()
    }

    @Test
    fun `update and clear option measurements`() {
        val product = productBuilderProvider.get().build(brand)

        val measurements1 = Measurements(
            massUnit = MassUnit.KILOGRAMS,
            weight = 0.45,
            distanceUnit = DistanceUnit.CENTIMETERS,
            length = 1.23,
            width = 2.34,
            height = 3.45,
        )
        var productUpdate = product.copy(
            options = listOf(product.options.single().copy(measurements = measurements1)),
        )

        var updatedProduct = brandUser.updateProduct(productUpdate).product!!
        assertThat(updatedProduct.options.single().measurements).isEqualTo(measurements1)

        val measurements2 = Measurements(massUnit = MassUnit.POUNDS, weight = 1.45)
        productUpdate = updatedProduct.copy(
            options = listOf(product.options.single().copy(measurements = measurements2)),
        )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!
        assertThat(updatedProduct.options.single().measurements).isEqualTo(measurements2)

        productUpdate = updatedProduct.copy(
            options = listOf(product.options.single().copy(measurements = null)),
        )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!
        assertThat(updatedProduct.options.single().measurements).isEqualTo(measurements2)

        val emptyMeasurements = Measurements()
        productUpdate = updatedProduct.copy(
            options = listOf(product.options.single().copy(measurements = emptyMeasurements)),
        )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!
        with(updatedProduct.options.single().measurements!!) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
            assertThat(distanceUnit).isNull()
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }
    }

    @Test
    fun `cannot dismiss the swatch promotion banner if the product does not belong to the brand user`() {
        val productToken = productBuilderProvider.get().build(brand).token!!

        val brand2 = brandBuilderProvider.get().build()
        val brandUser2 = brandUserTesterFactory.signUp(brand2)

        assertThatThrownBy { brandUser2.dismissSwatchPromotionBanner(productToken) }.isInstanceOf<SessionException>()
    }

    @Test
    fun `getProductResponse returns swatchPromotionBannerDismissed`() {
        val productToken1 = productBuilderProvider.get().build(brand).token!!
        val productToken2 = productBuilderProvider.get().build(brand).token!!

        assertThat(brandUser.getProductResponse(productToken1).swatchPromotionBannerDismissed).isFalse()
        assertThat(brandUser.getProductResponse(productToken2).swatchPromotionBannerDismissed).isFalse()

        brandUser.dismissSwatchPromotionBanner(productToken2)

        assertThat(brandUser.getProductResponse(productToken1).swatchPromotionBannerDismissed).isFalse()
        assertThat(brandUser.getProductResponse(productToken2).swatchPromotionBannerDismissed).isTrue()

        // does not throw if the same product token is being use in dismissSwatchPromotionBanner more than once
        brandUser.dismissSwatchPromotionBanner(productToken2)

        assertThat(brandUser.getProductResponse(productToken1).swatchPromotionBannerDismissed).isFalse()
        assertThat(brandUser.getProductResponse(productToken2).swatchPromotionBannerDismissed).isTrue()
    }

    @Test
    fun `measurements are double-written to physical_measurements table`() {
        val measurements = Measurements(
            distanceUnit = DistanceUnit.INCHES,
            height = 10.0,
            length = 8.0,
            width = 5.0,
            massUnit = MassUnit.POUNDS,
            weight = 5.0,
        )
        val product = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Colour", value_ = "Red")),
                brandCode = "RED",
            ) { this.measurements(measurements) }
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductQueries.findByToken(session, product.token!!).getNonDeletedOptions().single()
            with(dbOption.physicalMeasurements) {
                assertThat(dimension)
                    .isEqualTo(Dimension(length = 8.0, width = 5.0, height = 10.0, unit = DistanceUnit.INCHES))
                assertThat(weight).isEqualTo(Weight(5.0, MassUnit.POUNDS))
            }
        }

        val newMeasurements = Measurements()
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.options.single().copy(measurements = newMeasurements),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductQueries.findByToken(session, product.token!!).getNonDeletedOptions().single()
            with(dbOption.physicalMeasurements) {
                assertThat(dimension).isNull()
                assertThat(weight).isNull()
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `product name, description and 'made in' are translated`() {
        val brand = brandBuilderProvider.get()
            .setMadeIn(Country.CAN)
            .build()

        val retailerEng = retailerUserTesterFactory.signUp(localeKey = LocaleKey.ENGLISH)
        val retailerFra = retailerUserTesterFactory.signUp(localeKey = LocaleKey.FRENCH)
        val product = productBuilderProvider.get()
            .setName("Product Name")
            .setDescription("Product Description")
            .setMadeInCountry(Country.USA)
            .setLifecycleState(PUBLISHED)
            .build(brand)
        val productNoMadeIn = productBuilderProvider.get()
            .setName("Product Name")
            .setDescription("Product Description")
            .setLifecycleState(PUBLISHED)
            .build(brand)

        // original string is null when user locale is the same as the original locale
        with(retailerEng.getProductResponseByToken(product.token!!)) {
            assertThat(userTranslatedProductName).isEqualTo(
                UserTranslatedString(
                    translated = "Product Name",
                    original = null,
                    originalLocaleId = null,
                ),
            )
            assertThat(userTranslatedProductDescription).isEqualTo(
                UserTranslatedString(
                    translated = "Product Description",
                    original = null,
                    originalLocaleId = null,
                ),
            )
            assertThat(userTranslatedProductMadeIn).isEqualTo(
                UserTranslatedString(
                    translated = "Made in United States",
                    original = null,
                    originalLocaleId = null,
                ),
            )
        }

        // translated string present when user locale is different than the original locale
        with(retailerFra.getProductResponseByToken(product.token!!)) {
            assertThat(userTranslatedProductName).isEqualTo(
                UserTranslatedString(
                    translated = "fr:Product Name",
                    original = "Product Name",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(userTranslatedProductDescription).isEqualTo(
                UserTranslatedString(
                    translated = "fr:Product Description",
                    original = "Product Description",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(userTranslatedProductMadeIn).isEqualTo(
                UserTranslatedString(
                    translated = "brand_view.made_in:États-Unis",
                    original = "Made in United States",
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
        }

        // brand made in is used in place of product made in when none is available
        with(retailerEng.getProductResponseByToken(productNoMadeIn.token!!)) {
            assertThat(userTranslatedProductMadeIn).isEqualTo(
                UserTranslatedString(
                    translated = "Made in Canada",
                    original = null,
                    originalLocaleId = null,
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `productDescription in ProductsResponse is null when product description is an empty string`() {
        val brand = brandBuilderProvider.get()
            .setMadeIn(Country.CAN)
            .build()
        val product = productBuilderProvider.get()
            .setName("Product Name")
            .setDescription("")
            .setMadeInCountry(Country.USA)
            .setLifecycleState(PUBLISHED)
            .build(brand)
        val productToken = product.token!!

        val retailerEng = retailerUserTesterFactory.signUp(localeKey = LocaleKey.ENGLISH)
        val retailerFra = retailerUserTesterFactory.signUp(localeKey = LocaleKey.FRENCH)

        assertThat(retailerEng.getProductResponseByToken(productToken).userTranslatedProductDescription).isNull()
        assertThat(retailerFra.getProductResponseByToken(productToken).userTranslatedProductDescription).isNull()
    }

    @Test
    fun `get products batch, when a non-existent product is requested, the product is not returned on the response`() {
        val productTokens = brandUser.getProducts(tokenStrings = listOf("p_missing")).map { it.token }
        assertThat(productTokens).isEmpty()
    }

    @Test
    fun `get products batch, invalid product tokens are skipped`() {
        val product = productBuilderProvider.get().build(brand)
        val productTokens = brandUser.getProducts(
            tokenStrings = listOf(product.token!!, "${product.token},p_other"),
        ).map { it.token }

        assertThat(productTokens).containsExactly(product.token)
    }

    @Test
    fun `get products batch, when only invalid product tokens are requested, no products are returned`() {
        val productTokens = brandUser.getProducts(tokenStrings = listOf("[object Object]")).map { it.token }

        assertThat(productTokens).isEmpty()
    }

    @Test
    fun `get products batch, admin impersonating brand can read the brand products`() {
        val product = productBuilderProvider.get().build(brand)
        val impersonatedBrandUser = adminUser.impersonate(brand)
        val productTokens = impersonatedBrandUser.getProducts(tokenStrings = listOf(product.token!!)).map { it.token }

        assertThat(productTokens).containsExactly(product.token)
    }

    @Test
    fun `get products batch, admin impersonating a brand cannot read products of another brand`() {
        val product = productBuilderProvider.get().build(brand)

        val brand2 = brandBuilderProvider.get().build()
        val impersonatedBrand2User = adminUser.impersonate(brand2)

        assertThatThrownBy {
            impersonatedBrand2User.getProducts(tokenStrings = listOf(product.token!!))
        }.isNotFound()
    }

    @Test
    fun `get products batch, admin editing as brand brand can read the brand products`() {
        val product = productBuilderProvider.get().build(brand)
        val productTokens = adminUser.editingAsBrand(brand) {
            adminUser.getProducts(tokenStrings = listOf(product.token!!)).map { it.token }
        }
        assertThat(productTokens).containsExactly(product.token)
    }

    @Test
    fun `get products batch, admin editing as brand cannot read products of another brand`() {
        val product = productBuilderProvider.get().build(brand)

        val brand2 = brandBuilderProvider.get().build()
        adminUser.editingAsBrand(brand2) {
            assertThatThrownBy {
                adminUser.getProducts(tokenStrings = listOf(product.token!!))
            }.isNotFound()
        }
    }

    @Test
    fun `get products batch, brand cannot read other brands products`() {
        val brand2 = brandBuilderProvider.get().build()
        val brandUser2 = brandUserTesterFactory.signUp(brand2)
        val product = productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser2.getProducts(tokenStrings = listOf(product.token!!))
        }.isNotFound()
    }

    @Test
    fun `get products batch, sale collections brand can read other brands products`() {
        val saleCollectionsBrand = brandBuilderProvider.get().build()
        val saleCollectionsBrandUser = brandUserTesterFactory.signUp(saleCollectionsBrand)
        settingsMutator.writeSingleValue(
            PredefinedTokensSetting.MAKER_MARKET_BRAND_TOKEN,
            saleCollectionsBrand.token.id,
        )
        val product = productBuilderProvider.get().build(brand)

        val productTokens = saleCollectionsBrandUser.getProducts(
            tokenStrings = listOf(product.token!!),
        ).map { it.token }

        assertThat(productTokens).containsExactly(product.token)
    }

    @Test
    fun `get products batch, admin can directly access any brand products without impersonation`() {
        val product = productBuilderProvider.get().build(brand)

        // Admin user should be able to access products directly without impersonating or editing as brand
        val productTokens = adminUser.getProducts(tokenStrings = listOf(product.token!!)).map { it.token }

        assertThat(productTokens).containsExactly(product.token)
    }

    @Test
    fun `do not filter product options in POST api product batch`() {
        val productToken = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        active = true,
                        wholesalePriceCents = 117_00L,
                        retailPriceCents = 343_00L,
                        lifecycleState = PUBLISHED,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        active = true,
                        wholesalePriceCents = 117_00L,
                        retailPriceCents = 343_00L,
                        lifecycleState = UNPUBLISHED,
                    ),
                ),
            )
            .build(brand)
            .token!!

        assertThat(brandUser.getProducts(tokenStrings = listOf(productToken)).single().options.map { it.lifecycleState })
            .containsExactlyInAnyOrder(PUBLISHED, UNPUBLISHED)
    }

    @Test
    fun `valid reduced tax rate is populated onto created product`() {
        val italianBrand = brandBuilderProvider.get().setBasedIn(Country.ITA).build()
        val italianBrandUser = brandUserTesterFactory.signUp(italianBrand)
        val createProductResponse = italianBrandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(italianBrandUser.brandToken),
            taxConfiguration = TaxConfiguration(countryRates = mapOf("ITA" to 0.05)),
        )
        assertThat(createProductResponse.taxConfiguration?.countryRates?.entries?.map { it.toPair() })
            .containsExactly("ITA" to 0.05)
    }

    @Test
    fun `default tax rate is not populated onto created product`() {
        val italianBrand = brandBuilderProvider.get().setBasedIn(Country.ITA).build()
        val italianBrandUser = brandUserTesterFactory.signUp(italianBrand)

        val createProductResponse = italianBrandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(italianBrandUser.brandToken),
            taxConfiguration = TaxConfiguration(countryRates = mapOf("ITA" to 0.22)),
        )
        assertThat(createProductResponse.taxConfiguration?.countryRates).isNull()
    }

    @Test
    fun `valid reduced rate is populated onto updated product`() {
        val italianBrand = brandBuilderProvider.get().setBasedIn(Country.ITA).setShopCurrency(EUR).build()
        val italianBrandUser = brandUserTesterFactory.signUp(italianBrand)
        val italianProduct = productBuilderProvider.get().build(italianBrand)

        val updatedProductResponse = italianBrandUser.updateProduct(
            product = italianProduct.toBrandProductUpdate(),
            taxConfiguration = TaxConfiguration(countryRates = mapOf("ITA" to 0.05)),
            updateTaxConfiguration = true,
        )
        assertThat(updatedProductResponse.taxConfiguration?.countryRates?.entries?.map { it.toPair() })
            .containsExactly("ITA" to 0.05)
    }

    @Test
    fun `default rate is not populated onto updated product`() {
        val italianBrand = brandBuilderProvider.get().setBasedIn(Country.ITA).setShopCurrency(EUR).build()
        val italianBrandUser = brandUserTesterFactory.signUp(italianBrand)
        val italianProduct = productBuilderProvider.get().build(italianBrand)

        val updatedProductResponse = italianBrandUser.updateProduct(
            product = italianProduct,
            taxConfiguration = TaxConfiguration(countryRates = mapOf("ITA" to 0.22)),
        )
        assertThat(updatedProductResponse.taxConfiguration?.countryRates).isNull()
    }

    @Test
    fun `can delete options with no price amount for either retail or wholesale by updating product`() {
        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("val", "1")),
                    wholesalePriceCents = 5_000L,
                    retailPriceCents = 10_000L,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("val", "2")),
                    wholesalePriceCents = 5_000L,
                    retailPriceCents = 10_000L,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("val", "3")),
                    wholesalePriceCents = 5_000L,
                    retailPriceCents = 10_000L,
                ),
            )
            .build(brand)

        val firstProductOptionToDelete = product.getOption("1")
        val secondProductOptionToDelete = product.getOption("2")

        val deletedFirstProductOptionWithNoWholesalePrice = firstProductOptionToDelete.copy(
            lifecycleState = SOFT_DELETED,
            wholesalePriceCents = null,
            prices = firstProductOptionToDelete.prices.map { it.copy(wholesalePrice = null) },
        )
        val deletedSecondProductOptionWithNoRetailPrice = secondProductOptionToDelete.copy(
            lifecycleState = SOFT_DELETED,
            retailPriceCents = null,
            prices = secondProductOptionToDelete.prices.map { it.copy(retailPrice = null) },
        )

        val productWithDeletedOptionWithNoPrice = product.copy(
            options = listOf(
                deletedFirstProductOptionWithNoWholesalePrice,
                deletedSecondProductOptionWithNoRetailPrice,
                product.getOption("3"),
            ),
        )

        val updatedProduct = brandUser.updateProduct(productWithDeletedOptionWithNoPrice).product

        assertThat(updatedProduct!!.options).extracting<String?> { it.token }
            // first and second options deleted
            .containsExactly(product.getOption("3").token)
    }

    @Test
    fun `updating published and unpublished products require both wholesale and retail prices if one is available`() {
        fun Product.nullWholesalePrice(): Product {
            val price = options.single().prices.single().copy(wholesalePrice = null)
            return copy(options = listOf(options.single().copy(prices = listOf(price))))
        }

        fun Product.nullRetailPrice(): Product {
            val price = options.single().prices.single().copy(retailPrice = null)
            return copy(options = listOf(options.single().copy(prices = listOf(price))))
        }

        val errorMessage = "must specify wholesalePrice and retailPrice together"

        val publishedProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThatThrownBy { brandUser.updateProduct(publishedProduct.nullWholesalePrice()) }.isBadRequest(errorMessage)
        assertThatThrownBy { brandUser.updateProduct(publishedProduct.nullRetailPrice()) }.isBadRequest(errorMessage)

        val unpublishedProduct = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        assertThatThrownBy { brandUser.updateProduct(unpublishedProduct.nullWholesalePrice()) }.isBadRequest(
            errorMessage,
        )
        assertThatThrownBy { brandUser.updateProduct(unpublishedProduct.nullRetailPrice()) }.isBadRequest(errorMessage)
    }

    @Test
    fun `can delete draft product option price by nulling wholesale and retail price`() {
        val usdPrice = ProductOption.Price(
            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
            wholesalePrice = moneyOf(5_000L, CurrencyUnit.USD),
            retailPrice = moneyOf(10_000L, CurrencyUnit.USD),
        )
        val gbpPrice = ProductOption.Price(
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
            wholesalePrice = moneyOf(5_000L, CurrencyUnit.GBP),
            retailPrice = moneyOf(10_000L, CurrencyUnit.GBP),
        )
        val draftProduct = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .setPrices(usdPrice, gbpPrice)
            .build(brand)

        val productOption = draftProduct.options.single()
        val productOptionToUpdate = productOption.copy(
            prices = listOf(usdPrice, gbpPrice.copy(wholesalePrice = null, retailPrice = null)),
        )

        val draftProductWithoutPrices = draftProduct.copy(options = listOf(productOptionToUpdate))

        val updatedProduct = brandUser.updateProduct(draftProductWithoutPrices).product!!

        assertThat(updatedProduct.options.single().prices).containsExactly(usdPrice)
    }

    @Test
    @RunJobs
    fun `updating via availableUnits field always updates as available inventory`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        brandUser.updateOnHandInventory(product, 10L)

        orderInventoryTestUtils.resetCommittedUnits(productOptionToken, 1L)

        brandUser.updateProduct(
            product.copy(
                options = product.options.map { it.copy(availableUnits = 15L) },
            ),
        )
        transactor.callPrimary { session ->
            with(ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)) {
                assertThat(replicatedOnHandUnits).isEqualTo(InventoryQuantity.Quantity(16L))
                assertThat(availableUnits).isEqualTo(InventoryQuantity.Quantity(15L))
            }
        }
    }

    @Test
    fun `retailer get product returns correct GTIN and sku data`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("size", "small", setup = { gtinCode("12345670").brandCode("SKU-S1") })
            .addProductOptionVariant("size", "large")
            .build(brand)

        val prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "s", setup = { gtinCode("8005125615469").brandCode("SKU-S") })
            .addProductOptionVariant("size", "xs", setup = { gtinCode(null).brandCode(null) })
            .addProductOptionVariant("size", "l", setup = { gtinCode("00614141004447").brandCode("SKU-L") })
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "m",
                setup = { gtinCode("12345670").brandCode("SKU-M") },
            ) // in reality GTIN is unique. This is just for testing
            .setPricesByWholesale(40_00L)
            .build(brand)

        val prepackCollection = ProductCollection(
            brandToken = brand.token.id,
            name = "This is a collection",
            description = "Cool!",
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = prepackProduct.options[0].token,
                    quantity = 12L,
                    productToken = prepackProduct.token,
                ),
                ProductCollectionItem(
                    productOptionToken = prepackProduct.options[1].token,
                    quantity = 12L,
                    productToken = prepackProduct.token,
                ),
                ProductCollectionItem(
                    productOptionToken = prepackProduct.options[2].token,
                    quantity = 12L,
                    productToken = prepackProduct.token,
                ),
                ProductCollectionItem(
                    productOptionToken = prepackProduct.options[3].token,
                    quantity = 12L,
                    productToken = prepackProduct.token,
                ),
            ),
        )

        brandUser.createOrUpdatePrepack(prepackCollection)

        val productResponse = retailerUser.getProduct(product.token!!)
        assertThat(productResponse.options.map { it.gtin }).containsExactlyInAnyOrder("12345670", null)
        assertThat(productResponse.options.map { it.brandCode }).containsExactlyInAnyOrder("SKU-S1", null)
        val prepackProductResponse = retailerUser.getProduct(prepackProduct.token!!)
        assertThat(prepackProductResponse.options.single().gtin).isEqualTo("8005125615469, 00614141004447, 12345670")
        assertThat(prepackProductResponse.options.single().brandCode).isEqualTo("SKU-S, SKU-L, SKU-M")
    }

    @Test
    fun `get products batch returns creation source when includeCreationSource is true`() {
        val product = productBuilderProvider.get().build(brand)

        // Without includeCreationSource, createdWith should be null
        val productsWithoutSource = brandUser.getProducts(
            tokenStrings = listOf(product.token!!),
            includeCreationSource = false,
        )
        assertThat(productsWithoutSource).hasSize(1)
        assertThat(productsWithoutSource.first().createdWith).isNull()

        // With includeCreationSource, createdWith should be populated
        val productsWithSource = brandUser.getProducts(
            tokenStrings = listOf(product.token!!),
            includeCreationSource = true,
        )
        assertThat(productsWithSource).hasSize(1)
        assertThat(productsWithSource.first().createdWith).isNotNull()

        // Verify the creation source matches what's in the database
        val dbCreationSource = creationSourceTestUtils.findForProduct(product.token!!)
        assertThat(dbCreationSource).isNotNull()
        assertThat(productsWithSource.first().createdWith).isEqualTo(dbCreationSource!!.createdWith)
    }

    @Test
    fun `get products batch with multiple products returns creation source for all products`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        val products = brandUser.getProducts(
            tokenStrings = listOf(product1.token!!, product2.token!!),
            includeCreationSource = true,
        )

        assertThat(products).hasSize(2)
        assertThat(products.map { it.createdWith }).allMatch { it != null }

        // Verify each product has the correct creation source
        for (product in products) {
            val dbCreationSource = creationSourceTestUtils.findForProduct(product.token!!)
            assertThat(dbCreationSource).isNotNull()
            assertThat(product.createdWith).isEqualTo(dbCreationSource!!.createdWith)
        }
    }

    private fun createBrandInvoice(brandUserTester: BrandUserTester, retailerToken: Token<RETAILER>): BrandInvoice {
        return brandUserTester.createBrandInvoice(
            CreateBrandInvoiceRequest(
                retailerToken = retailerToken.id,
                address = Address(
                    name = "Jeff Gulbronson",
                    address1 = "1455 Market St",
                    address2 = "Suite 600",
                    city = "San Francisco",
                    postalCode = "94107",
                    state = "CA",
                ),
            ),
        )
    }

    private fun assertProductTaxonomyTypeStatus(
        productToken: String,
        status: ProductTaxonomyTypeSource.Status?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val productTaxonomyTypeSource = ProductTaxonomyTypeSourceQueries.getOrNull(session, productToken.toToken())
            if (status == null) {
                assertThat(productTaxonomyTypeSource).isNull()
            } else {
                assertThat(productTaxonomyTypeSource?.status).isEqualTo(status)
            }
        }
    }

    private fun searchForProductsFromBrand(brandToken: String): List<Product> {
        val lifecycleState = Product.LifecycleState.entries.toSet() - SOFT_DELETED
        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = session.createYawnCriteria(DbCatalogProductTable) { products ->
                addEq(products.brandToken, brandToken.toToken<BRAND>())
                addIn(products.states.lifecycleState, lifecycleState)
            }.list()
            wireAdapter.toWire(dbProducts)
        }
    }

    private fun setFaireLocationOnHand(product: Product, option: ProductOption, onHand: Long) {
        transactor.callPrimary { session ->
            val locationToken = inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
            locationInventoryFactory.create(
                session = session,
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                productOptionToken = option.token!!.toToken(),
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity.get(onHand),
            )
        }
    }
}

private fun Product.assertStyleGroupEntry(
    styleGroupEntry: Product.OptionTokenList,
    orderedOptionNames: List<String>,
    sellingMethod: Product.SellingMethod,
    styleVariationNames: List<String>,
    styleVariationValues: List<String>,
) {
    val styleVariations = styleVariationNames
        .zip(styleVariationValues)
        .map { ProductVariation(name = it.first, value_ = it.second) }

    with(styleGroupEntry) {
        assertThat(optionTokens).containsExactly(*(orderedOptionNames.map { getOptionByName(it).token }).toTypedArray())
        assertThat(sellingMethod).isEqualTo(sellingMethod)
        assertThat(styleVariations).containsExactly(*(styleVariations).toTypedArray())
    }
}
