package com.faire.catalogs.products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeUpdateService
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.images.FakeInternalImageServiceApi
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_OPTIONS_FOR_A_VARIATION
import com.faire.product.exceptions.ProductValidationException.Type.IMAGE_URL_CANNOT_BE_DOWNLOADED
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED
import com.faire.product.getOption
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.CreateCheckedImagesResponse.Rejection.Reason.HOST_NOT_ALLOWED
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NO_OPTION_MUTATION_FIELDS = FieldMask(paths = listOf("nonExistentField"))

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductManagerTest {
    @MiskTestModule
    private val module = ProductManagerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productLeadTimeUpdateService: ProductLeadTimeUpdateService

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `creating an option creates its option-level available inventory row`() {
        val createdProduct = productManager.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id).toBrandProductUpdate(),
            ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            ),
        )

        val optionTokens = createdProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        val availableRowTokens = transactor.callPrimaryReadOnly { session ->
            optionTokens.mapNotNull { ProductOptionAvailableInventoryUnitQueries.findByTokenOrNull(session, it)?.token }
        }
        assertThat(availableRowTokens).containsExactlyInAnyOrderElementsOf(optionTokens)
    }

    @Test
    fun `replaying a create with the same idempotence token returns the existing product without creating images`() {
        val productCreate = productCreateWithIdempotenceToken()
        val createdProduct = productManager.createProduct(productCreate, BRAND_PORTAL_SOURCE)
        internalImageServiceApi.clearCallCounts()

        val replayResult = productManager.createProductWithResult(productCreate, BRAND_PORTAL_SOURCE)

        with(replayResult) {
            assertThat(wasCreated).isFalse()
            assertThat(product.token).isEqualTo(createdProduct.token)
        }
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `replaying a create for a deleted product is rejected without creating images`() {
        val productCreate = productCreateWithIdempotenceToken()
        val createdProduct = productManager.createProduct(productCreate, BRAND_PORTAL_SOURCE)
        productLifecycleStateService.deleteProduct(createdProduct.token!!.toToken(), BRAND_PORTAL_SOURCE)
        internalImageServiceApi.clearCallCounts()

        assertThatThrownBy { productManager.createProduct(productCreate, BRAND_PORTAL_SOURCE) }
            .isBadRequest("A deleted product with idempotence_token $PRODUCT_IDEMPOTENCE_TOKEN already exists")
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `creating a product with a retail price above the maximum is rejected without creating images`() {
        val productCreate = productBuilderProvider.get()
            .setProductAndOptionPrice(wholesalePriceUsdCents = OVER_MAXIMUM_RETAIL_WHOLESALE_PRICE_CENTS)
            .getDraftProduct(brand.token.id)
            .toBrandProductUpdate()
        internalImageServiceApi.clearCallCounts()

        assertThatThrownBy { productManager.createProduct(productCreate, BRAND_PORTAL_SOURCE) }
            .isServiceException(RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED)
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
    }

    private fun productCreateWithIdempotenceToken(): BrandProductUpdate {
        return productBuilderProvider.get()
            .setIdempotenceToken(PRODUCT_IDEMPOTENCE_TOKEN)
            .getDraftProduct(brand.token.id)
            .toBrandProductUpdate()
    }

    @Test
    fun `allowSalesWhenOutOfStock update recomputes every option`() {
        val product = productBuilderProvider.get()
            .setAllowSalesWhenOutOfStock(false)
            .addProductOptions(
                ProductOption(
                    availableUnits = 0L,
                    variations = listOf(ProductVariation("letter", "A")),
                ).addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L)),
                ProductOption(
                    availableUnits = 0L,
                    variations = listOf(ProductVariation("letter", "B")),
                ).addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 45_00L, retailPriceMinor = 90_00L)),
            )
            .build(brand)
        assertThat(product.getOption("A").state).isEqualTo(SALES_PAUSED)
        assertThat(product.getOption("B").state).isEqualTo(SALES_PAUSED)
        val optionTokenA = product.getOption("A").token!!
        val optionTokenB = product.getOption("B").token!!
        val initialOptionVersions = productOptionVersions(product.token!!)

        val updatedProduct = productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                allowSalesWhenOutOfStock = true,
                // Option B is present only to exercise the option-bearing update path; its option-level mask
                // intentionally matches no real fields. The product-level availability change must still recompute
                // and write every option, including sibling A, because both options become sellable.
                options = listOf(
                    product.getOption("B").toBrandProductOptionUpdate(updateMask = NO_OPTION_MUTATION_FIELDS),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::allowSalesWhenOutOfStock)
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
        )

        assertThat(updatedProduct.getOption("A").state).isEqualTo(FOR_SALE)
        assertThat(updatedProduct.getOption("B").state).isEqualTo(FOR_SALE)
        val updatedOptionVersions = productOptionVersions(product.token!!)
        assertThat(updatedOptionVersions.getValue(optionTokenA))
            .isGreaterThan(initialOptionVersions.getValue(optionTokenA))
        assertThat(updatedOptionVersions.getValue(optionTokenB))
            .isGreaterThan(initialOptionVersions.getValue(optionTokenB))
    }

    @Test
    fun `partial option price update does not mutate untouched sibling options`() {
        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(variations = listOf(ProductVariation("letter", "A")))
                    .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L)),
                ProductOption(variations = listOf(ProductVariation("letter", "B")))
                    .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 45_00L, retailPriceMinor = 90_00L)),
            )
            .build(brand)
        val optionTokenA = product.getOption("A").token!!
        val optionTokenB = product.getOption("B").token!!
        val initialOptionVersions = productOptionVersions(product.token!!)

        productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    product.getOption("B")
                        .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 55_00L, retailPriceMinor = 110_00L))
                        .toBrandProductOptionUpdate()
                        .copy(
                            lifecycleState = product.getOption("B").lifecycleState,
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::lifecycleState)
                                .add(BrandProductOptionUpdate::prices)
                                .build(),
                        ),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::options)
                    .build(),
            ),
        )

        val updatedOptionVersions = productOptionVersions(product.token!!)
        assertThat(updatedOptionVersions.getValue(optionTokenA))
            .isEqualTo(initialOptionVersions.getValue(optionTokenA))
        assertThat(updatedOptionVersions.getValue(optionTokenB))
            .isGreaterThan(initialOptionVersions.getValue(optionTokenB))
    }

    @Test
    fun `creating a product with an image url that can never be downloaded creates no product`() {
        internalImageServiceApi.rejectedSourceUrls[UNDOWNLOADABLE_IMAGE_URL] = HOST_NOT_ALLOWED
        val draftProduct = productBuilderProvider.get()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = UNDOWNLOADABLE_IMAGE_URL)))
            .getDraftProduct(brand.token.id)

        assertThatThrownBy {
            productManager.createProduct(draftProduct.toBrandProductUpdate(), BRAND_PORTAL_SOURCE)
        }
            .isServiceException(IMAGE_URL_CANNOT_BE_DOWNLOADED)
            .satisfies { error ->
                assertThat((error as ProductValidationException).debugMessage).contains(UNDOWNLOADABLE_IMAGE_URL)
            }

        val productTokens = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokenForBrand(session, brand.token)
        }
        assertThat(productTokens).isEmpty()
    }

    @Test
    fun `updating a product with an image url that can never be downloaded leaves its existing images unchanged`() {
        val product = productBuilderProvider.get().build(brand)
        internalImageServiceApi.clearCallCounts()
        internalImageServiceApi.rejectedSourceUrls[UNDOWNLOADABLE_IMAGE_URL] = HOST_NOT_ALLOWED

        assertThatThrownBy {
            productManager.updateProduct(
                product.toBrandProductUpdate().copy(
                    images = listOf(
                        product.images.single().copy(tags = listOf("updated")),
                        Image(type = Image.Type.PRODUCT, url = UNDOWNLOADABLE_IMAGE_URL),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::images)
                        .build(),
                ),
            )
        }.isServiceException(IMAGE_URL_CANNOT_BE_DOWNLOADED)

        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `creating a product keeps image urls that can never be downloaded when rejecting them is off`() {
        settingsMutator.writeSingleValue(ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104, false)
        internalImageServiceApi.rejectedSourceUrls[UNDOWNLOADABLE_IMAGE_URL] = HOST_NOT_ALLOWED
        val draftProduct = productBuilderProvider.get()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = UNDOWNLOADABLE_IMAGE_URL)))
            .getDraftProduct(brand.token.id)

        val createdProduct = productManager.createProduct(draftProduct.toBrandProductUpdate(), BRAND_PORTAL_SOURCE)

        assertThat(createdProduct.images.map { it.url }).containsExactly(UNDOWNLOADABLE_IMAGE_URL)
        assertThat(internalImageServiceApi.createCheckedImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `retrying a failed option create reuses the option and product level images the failed attempt created`() {
        val product = productWithLetterOptions("A", "B")
        val optionCreate = productUpdateCreatingOptionWithProductLevelImage(product)

        assertThatThrownBy { productManager.updateProduct(optionCreate) }
            .isServiceException(DUPLICATE_OPTIONS_FOR_A_VARIATION)
        val imageCountAfterFailedAttempt = internalImageServiceApi.images.size
        val failedAttemptImageTokens = imageTokensByIdempotenceToken(internalImageServiceApi.createImagesRequests.last())
        renameLetterOption(product, from = "A", to = "C")

        val updatedProduct = productManager.updateProduct(optionCreate)

        assertThat(internalImageServiceApi.images.size).isEqualTo(imageCountAfterFailedAttempt)
        assertThat(imageTokensByIdempotenceToken(internalImageServiceApi.createImagesRequests.last()))
            .isEqualTo(failedAttemptImageTokens)
            .hasSize(2)
        assertThat(updatedProduct.images.map { it.token } + updatedProduct.getOption("A").images.single().token)
            .containsAll(failedAttemptImageTokens.values)
    }

    @Test
    fun `retrying a failed option create creates new images when stable image tokens are off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112, false, brand.token.id)
        val product = productWithLetterOptions("A", "B")
        val optionCreate = productUpdateCreatingOptionWithProductLevelImage(product)

        assertThatThrownBy { productManager.updateProduct(optionCreate) }
            .isServiceException(DUPLICATE_OPTIONS_FOR_A_VARIATION)
        val imageCountAfterFailedAttempt = internalImageServiceApi.images.size
        renameLetterOption(product, from = "A", to = "C")

        productManager.updateProduct(optionCreate)

        assertThat(internalImageServiceApi.images.size).isEqualTo(imageCountAfterFailedAttempt + 2)
        assertThat(internalImageServiceApi.createImagesRequests.map { it.brandToken }).containsOnlyNulls()
    }

    @Test
    fun `new options sharing an image url get separate images`() {
        val product = productWithLetterOptions("A")

        val updatedProduct = productManager.updateProduct(
            productUpdateCreatingOptions(
                product,
                newOptionUpdate(NEW_OPTION_IDEMPOTENCE_TOKEN, letter = "B"),
                newOptionUpdate(OTHER_NEW_OPTION_IDEMPOTENCE_TOKEN, letter = "C"),
            ),
        )

        val request = internalImageServiceApi.createImagesRequests.last()
        assertThat(request.brandToken).isEqualTo(brand.token.id)
        assertThat(request.imageCreates.map { it.idempotenceToken }).doesNotHaveDuplicates()
        assertThat(listOf("B", "C").map { updatedProduct.getOption(it).images.single().token })
            .doesNotHaveDuplicates()
    }

    private fun productWithLetterOptions(vararg letters: String): Product {
        return productBuilderProvider.get()
            .addProductOptions(*letters.map { letterOption(it) }.toTypedArray())
            .build(brand)
    }

    private fun newOptionUpdate(idempotenceToken: String, letter: String): BrandProductOptionUpdate {
        return letterOption(letter)
            .toBrandProductOptionUpdate()
            .copy(
                idempotenceToken = idempotenceToken,
                images = listOf(Image(type = Image.Type.PRODUCT, url = NEW_OPTION_IMAGE_URL)),
            )
    }

    private fun letterOption(letter: String): ProductOption {
        return ProductOption(variations = listOf(ProductVariation("letter", letter)))
            .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L))
    }

    private fun productUpdateCreatingOptions(
        product: Product,
        vararg newOptions: BrandProductOptionUpdate,
    ): BrandProductUpdate {
        return product.toBrandProductUpdate().copy(
            options = newOptions.toList(),
            variationMap = LETTER_VARIATION_MAP,
            updateMask = OPTIONS_AND_VARIATION_MAP_MASK,
        )
    }

    private fun productUpdateCreatingOptionWithProductLevelImage(product: Product): BrandProductUpdate {
        return productUpdateCreatingOptions(product, newOptionUpdate(NEW_OPTION_IDEMPOTENCE_TOKEN, letter = "A")).copy(
            images = product.images + Image(type = Image.Type.PRODUCT, url = NEW_OPTION_IMAGE_URL),
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::options)
                .add(BrandProductUpdate::variationMap)
                .add(BrandProductUpdate::images)
                .build(),
        )
    }

    private fun imageTokensByIdempotenceToken(request: CreateImagesRequest): Map<String?, String?> {
        return request.imageCreates.associate { imageCreate ->
            imageCreate.idempotenceToken to internalImageServiceApi.images.values
                .single { it.idempotenceToken == imageCreate.idempotenceToken }
                .token
        }
    }

    private fun renameLetterOption(product: Product, from: String, to: String) {
        productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                options = listOf(
                    product.getOption(from)
                        .toBrandProductOptionUpdate(
                            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                .add(BrandProductOptionUpdate::variations)
                                .build(),
                        )
                        .copy(variations = listOf(ProductVariation("letter", to))),
                ),
                variationMap = LETTER_VARIATION_MAP,
                updateMask = OPTIONS_AND_VARIATION_MAP_MASK,
            ),
        )
    }

    @Test
    fun `create product with multiple customizations when improved customization fields enabled`() {
        val charge = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(0, USD),
        )
        val nameCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            fieldName = "Name",
            active = true,
            additionalCharges = listOf(charge),
        )
        val fontCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            fieldName = "Font",
            active = true,
            additionalCharges = listOf(charge),
        )
        val draftProduct = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)
            .copy(customizations = listOf(nameCustomization, fontCustomization))

        val createdProduct = productManager.createProduct(
            draftProduct.toBrandProductUpdate(),
            ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            ),
        )

        assertThat(createdProduct.customizations).hasSize(2)
        assertThat(createdProduct.customizations.map { it.fieldName }).containsExactlyInAnyOrder("Name", "Font")
    }

    @Test
    fun `update product to add multiple customizations at once when improved customization fields enabled`() {
        val charge = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(0, USD),
        )
        val nameCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            fieldName = "Name",
            active = true,
            additionalCharges = listOf(charge),
        )
        val fontCustomization = ProductCustomization(
            type = CustomizationType.TEXT,
            fieldName = "Font",
            active = true,
            additionalCharges = listOf(charge),
        )
        val product = productBuilderProvider.get().build(brand)

        val updatedProduct = productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                customizations = listOf(nameCustomization, fontCustomization),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::customizations)
                    .build(),
            ),
        )

        assertThat(updatedProduct.customizations).hasSize(2)
        assertThat(updatedProduct.customizations.map { it.fieldName }).containsExactlyInAnyOrder("Name", "Font")
    }

    @Test
    fun `customizations reload in the order the brand added them`() {
        val fieldNames = listOf("Name", "Font", "Color", "Size")
        val createdProduct = createProductWithCustomizations(fieldNames)
        val productToken = checkNotNull(createdProduct.token)

        assertThat(persistedCustomizationFieldNames(productToken)).containsExactlyElementsOf(fieldNames)

        updateCustomizations(
            createdProduct,
            createdProduct.customizations + ProductCustomization(
                type = CustomizationType.TEXT,
                fieldName = "Message",
                active = true,
                additionalCharges = listOf(ZERO_CHARGE),
            ),
        )

        assertThat(persistedCustomizationFieldNames(productToken)).containsExactlyElementsOf(fieldNames + "Message")
    }

    @Test
    fun `updating with every customization reorders them to the request order`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font", "Color"))
        val productToken = checkNotNull(createdProduct.token)

        val updatedProduct = updateCustomizations(createdProduct, createdProduct.customizations.reversed())

        assertThat(updatedProduct.customizations.map { it.fieldName }).containsExactly("Color", "Font", "Name")
        assertThat(persistedCustomizationFieldNames(productToken)).containsExactly("Color", "Font", "Name")
    }

    @Test
    fun `updating with only some customizations keeps the existing order`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font", "Color"))
        val productToken = checkNotNull(createdProduct.token)

        updateCustomizations(createdProduct, listOf(createdProduct.customizations.last()))

        assertThat(persistedCustomizationFieldNames(productToken)).containsExactly("Name", "Font", "Color")
    }

    @Test
    fun `a v2 write stores the product level moq and required on every active field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                minOrderQuantity = PRODUCT_MIN_ORDER_QUANTITY,
                required = true,
                customizations = listOf(
                    ProductCustomizationV2(token = name, type = CustomizationType.TEXT, active = true),
                    ProductCustomizationV2(token = font, type = CustomizationType.TEXT, active = true),
                ),
            ),
            productMinOrderQuantity = PRODUCT_MIN_ORDER_QUANTITY,
        )

        val activeRows = updatedProduct.customizations.filter { it.active == true }
        assertThat(activeRows.map { it.minOrderQuantity }).containsExactly(
            PRODUCT_MIN_ORDER_QUANTITY,
            PRODUCT_MIN_ORDER_QUANTITY,
        )
        assertThat(activeRows.map { it.required }).containsExactly(true, true)
        with(updatedProduct.customizationsV2!!) {
            assertThat(minOrderQuantity).isEqualTo(PRODUCT_MIN_ORDER_QUANTITY)
            assertThat(required).isTrue()
        }
    }

    @Test
    fun `a v2 write stores the fee on the first field in request order`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font", "Color"))
        val (name, font, color) = createdProduct.customizations.map { it.token!! }

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                required = false,
                customizations = listOf(
                    ProductCustomizationV2(token = color, active = true),
                    ProductCustomizationV2(token = name, active = true),
                    ProductCustomizationV2(token = font, active = false),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.token, it.active, it.additionalCharges) })
            .containsExactly(
                Triple(color, true, listOf(FIVE_DOLLAR_CHARGE)),
                Triple(name, true, listOf(ZERO_CHARGE)),
                Triple(font, false, listOf(ZERO_CHARGE)),
            )
        with(updatedProduct.customizationsV2!!) {
            assertThat(customizations.map { it.token to it.active })
                .containsExactly(color to true, name to true, font to false)
            assertThat(additionalCharges).containsExactly(FIVE_DOLLAR_CHARGE)
            assertThat(required).isFalse()
        }
    }

    @Test
    fun `a v2 write that removes the first field moves the product level fee to the next active field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = false),
                    ProductCustomizationV2(token = font, active = true),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.token, it.active, it.additionalCharges) })
            .containsExactly(
                Triple(name, false, listOf(ZERO_CHARGE)),
                Triple(font, true, listOf(FIVE_DOLLAR_CHARGE)),
            )
    }

    @Test
    fun `a v2 write that removes every field keeps the product level fee on the first field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = false),
                    ProductCustomizationV2(token = font, active = false),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.token, it.active, it.additionalCharges) })
            .containsExactly(
                Triple(name, false, listOf(FIVE_DOLLAR_CHARGE)),
                Triple(font, false, listOf(ZERO_CHARGE)),
            )
    }

    @Test
    fun `a v2 write that adds a field in front of the first moves the product level fee to the new field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name"))
        val name = createdProduct.customizations.single().token!!

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                customizations = listOf(
                    ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Color", active = true),
                    ProductCustomizationV2(token = name, active = true),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.fieldName, it.active, it.additionalCharges) })
            .containsExactly(
                Triple("Color", true, listOf(FIVE_DOLLAR_CHARGE)),
                Triple("Name", true, listOf(ZERO_CHARGE)),
            )
    }

    @Test
    fun `a v2 write creates new fields with the product level fee`() {
        val product = productBuilderProvider.get().build(brand)

        val updatedProduct = updateCustomizationsV2(
            product,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                customizations = listOf(
                    ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Name", active = true),
                ),
            ),
        )

        with(updatedProduct.customizations.single()) {
            assertThat(fieldName).isEqualTo("Name")
            assertThat(additionalCharges).containsExactly(FIVE_DOLLAR_CHARGE)
        }
    }

    @Test
    fun `a write that sends both customizations and customizationsV2 prefers v2`() {
        val createdProduct = createProductWithCustomizations(listOf("Name"))
        val nameToken = createdProduct.customizations.single().token!!

        val updatedProduct = productManager.updateProduct(
            createdProduct.toBrandProductUpdate().copy(
                customizations = listOf(createdProduct.customizations.single().copy(active = false)),
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                    customizations = listOf(ProductCustomizationV2(token = nameToken, active = true)),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::customizations).build(),
            ),
        )

        with(updatedProduct.customizations.single()) {
            assertThat(token).isEqualTo(nameToken)
            assertThat(active).isTrue()
            assertThat(additionalCharges).containsExactly(FIVE_DOLLAR_CHARGE)
        }
    }

    @Test
    fun `a v2 value under an all fields mask is written`() {
        val createdProduct = createProductWithCustomizations(listOf("Name"))
        val nameToken = createdProduct.customizations.single().token!!

        val updatedProduct = productManager.updateProduct(
            createdProduct.toBrandProductUpdate().copy(
                customizations = listOf(),
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                    customizations = listOf(ProductCustomizationV2(token = nameToken, active = true)),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.single().additionalCharges).containsExactly(FIVE_DOLLAR_CHARGE)
    }

    @Test
    fun `a v2 value outside the update mask is ignored`() {
        val createdProduct = createProductWithCustomizations(listOf("Name"))
        val nameToken = createdProduct.customizations.single().token!!

        val updatedProduct = productManager.updateProduct(
            createdProduct.toBrandProductUpdate().copy(
                name = "Renamed",
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                    customizations = listOf(ProductCustomizationV2(token = nameToken, active = false)),
                ),
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::name).build(),
            ),
        )

        with(updatedProduct.customizations.single()) {
            assertThat(active).isTrue()
            assertThat(additionalCharges).containsExactly(ZERO_CHARGE)
        }
    }

    @Test
    fun `a v2 write leaves fields it does not send unchanged`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val nameToken = createdProduct.customizations.first().token!!

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                customizations = listOf(ProductCustomizationV2(token = nameToken, active = true)),
            ),
        )

        assertThat(updatedProduct.customizations.map { it.active }).containsExactly(true, true)
    }

    @Test
    fun `a v2 create stores the product level fee on the first field`() {
        val draftProduct = productBuilderProvider.get().getDraftProduct(brand.token.id)

        val createdProduct = productManager.createProduct(
            draftProduct.toBrandProductUpdate().copy(
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(FIVE_DOLLAR_CHARGE),
                    customizations = listOf(
                        ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Name", active = true),
                        ProductCustomizationV2(type = CustomizationType.TEXT, fieldName = "Font", active = true),
                    ),
                ),
            ),
            BRAND_PORTAL_SOURCE,
        )

        assertThat(createdProduct.customizations.map { it.fieldName to it.additionalCharges })
            .containsExactly("Name" to listOf(FIVE_DOLLAR_CHARGE), "Font" to listOf(ZERO_CHARGE))
    }

    @Test
    fun `a v1 write whose fields disagree on fee is stored as sent`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))

        val updatedProduct = updateCustomizations(
            createdProduct,
            listOf(
                createdProduct.customizations[0],
                createdProduct.customizations[1].copy(additionalCharges = listOf(FIVE_DOLLAR_CHARGE)),
            ),
        )

        assertThat(updatedProduct.customizations.map { it.additionalCharges })
            .containsExactly(listOf(ZERO_CHARGE), listOf(FIVE_DOLLAR_CHARGE))
    }

    @Test
    fun `a v2 write stores the instructions on the first active field and clears them on the other fields`() {
        for (fieldCount in listOf(1, 2, 5)) {
            val createdProduct = createProductWithCustomizations(List(fieldCount) { "Field $it" })
            val withStoredInstructions = updateCustomizations(
                createdProduct,
                createdProduct.customizations.mapIndexed { index, customization ->
                    customization.copy(instructions = "Stored $index")
                },
            )

            val updatedProduct = updateCustomizationsV2(
                withStoredInstructions,
                withStoredInstructions.customizationsV2().copy(instructions = INSTRUCTIONS),
            )

            assertThat(updatedProduct.customizations.map { it.instructions })
                .containsExactlyElementsOf(listOf(INSTRUCTIONS) + List(fieldCount - 1) { "" })
            assertThat(updatedProduct.customizationsV2!!.instructions).isEqualTo(INSTRUCTIONS)
        }
    }

    @Test
    fun `a v2 write that removes the first field moves the instructions to the next active field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }
        val withInstructions = updateCustomizationsV2(
            createdProduct,
            createdProduct.customizationsV2().copy(instructions = INSTRUCTIONS),
        )

        val updatedProduct = updateCustomizationsV2(
            withInstructions,
            ProductCustomizationsV2(
                instructions = INSTRUCTIONS,
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = false),
                    ProductCustomizationV2(token = font, active = true),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.token, it.active, it.instructions) })
            .containsExactly(Triple(name, false, ""), Triple(font, true, INSTRUCTIONS))
        assertThat(updatedProduct.customizationsV2!!.instructions).isEqualTo(INSTRUCTIONS)
    }

    @Test
    fun `a v2 write that removes every field keeps the instructions on the first field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }

        val updatedProduct = updateCustomizationsV2(
            createdProduct,
            ProductCustomizationsV2(
                instructions = INSTRUCTIONS,
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = false),
                    ProductCustomizationV2(token = font, active = false),
                ),
            ),
        )

        assertThat(updatedProduct.customizations.map { Triple(it.token, it.active, it.instructions) })
            .containsExactly(Triple(name, false, INSTRUCTIONS), Triple(font, false, ""))
        assertThat(updatedProduct.customizationsV2!!.instructions).isEqualTo(INSTRUCTIONS)
    }

    @Test
    fun `empty v2 instructions clear every field`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val withInstructions = updateCustomizations(
            createdProduct,
            createdProduct.customizations.map { it.copy(instructions = INSTRUCTIONS) },
        )

        val updatedProduct = updateCustomizationsV2(
            withInstructions,
            withInstructions.customizationsV2().copy(instructions = ""),
        )

        assertThat(updatedProduct.customizations.map { it.instructions }).containsExactly("", "")
        assertThat(updatedProduct.customizationsV2!!.instructions).isEqualTo("")
    }

    @Test
    fun `unset v2 instructions leave the product level field as stored and clear the other fields`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val withInstructions = updateCustomizations(
            createdProduct,
            createdProduct.customizations.map { it.copy(instructions = INSTRUCTIONS) },
        )

        val updatedProduct = updateCustomizationsV2(
            withInstructions,
            withInstructions.customizationsV2().copy(instructions = null),
        )

        assertThat(updatedProduct.customizations.map { it.instructions }).containsExactly(INSTRUCTIONS, "")
        assertThat(updatedProduct.customizationsV2!!.instructions).isEqualTo(INSTRUCTIONS)
    }

    @Test
    fun `clearing the instructions after they moved between fields reads back as empty`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))
        val (name, font) = createdProduct.customizations.map { it.token!! }
        val withInstructions = updateCustomizationsV2(
            createdProduct,
            createdProduct.customizationsV2().copy(instructions = INSTRUCTIONS),
        )
        val withNameRemoved = updateCustomizationsV2(
            withInstructions,
            ProductCustomizationsV2(
                instructions = INSTRUCTIONS,
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = false),
                    ProductCustomizationV2(token = font, active = true),
                ),
            ),
        )
        val withNameRestored = updateCustomizationsV2(
            withNameRemoved,
            ProductCustomizationsV2(
                instructions = STORED_INSTRUCTIONS,
                customizations = listOf(
                    ProductCustomizationV2(token = name, active = true),
                    ProductCustomizationV2(token = font, active = true),
                ),
            ),
        )
        assertThat(withNameRestored.customizations.map { it.instructions }).containsExactly(STORED_INSTRUCTIONS, "")

        val cleared = updateCustomizationsV2(
            withNameRestored,
            withNameRestored.customizationsV2().copy(instructions = ""),
        )

        assertThat(cleared.customizations.map { it.instructions }).containsExactly("", "")
        assertThat(cleared.customizationsV2!!.instructions).isEqualTo("")
    }

    @Test
    fun `a v1 write whose fields disagree on instructions is stored as sent`() {
        val createdProduct = createProductWithCustomizations(listOf("Name", "Font"))

        val updatedProduct = updateCustomizations(
            createdProduct,
            listOf(
                createdProduct.customizations[0],
                createdProduct.customizations[1].copy(instructions = INSTRUCTIONS),
            ),
        )

        assertThat(updatedProduct.customizations.map { it.instructions }).containsExactly("", INSTRUCTIONS)
    }

    private fun updateCustomizationsV2(
        product: Product,
        customizationsV2: ProductCustomizationsV2,
        productMinOrderQuantity: Long? = null,
    ): Product {
        val updateMaskBuilder = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::customizations)
        if (productMinOrderQuantity != null) {
            updateMaskBuilder.add(BrandProductUpdate::minOrderQuantity)
        }
        val brandProductUpdate = product.toBrandProductUpdate().copy(
            customizations = listOf(),
            customizationsV2 = customizationsV2,
            updateMask = updateMaskBuilder.build(),
        )
        return productManager.updateProduct(
            if (productMinOrderQuantity != null) {
                brandProductUpdate.copy(minOrderQuantity = productMinOrderQuantity)
            } else {
                brandProductUpdate
            },
        )
    }

    private fun createProductWithCustomizations(fieldNames: List<String>): Product {
        val draftProduct = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)
            .copy(
                customizations = fieldNames.map { fieldName ->
                    ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = fieldName,
                        active = true,
                        additionalCharges = listOf(ZERO_CHARGE),
                    )
                },
            )
        return productManager.createProduct(draftProduct.toBrandProductUpdate(), BRAND_PORTAL_SOURCE)
    }

    private fun updateCustomizations(product: Product, customizations: List<ProductCustomization>): Product {
        return productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                customizations = customizations,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::customizations)
                    .build(),
            ),
        )
    }

    @Test
    fun `removing last active customization deletes lead time override`() {
        val charge = ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(0, USD),
        )
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(fieldName = "Engraving", active = true, additionalCharges = listOf(charge)),
            )
            .build(brand)
        val productToken: Token<PRODUCT> = product.token!!.toToken()
        productLeadTimeUpdateService.updateProductLeadTime(
            productToken = productToken,
            leadTimeConfig = ProductLeadTimeConfig(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L),
        )
        assertThat(loadLeadTime(productToken)).isNotNull()

        val customizationToken = product.customizations.single().token!!
        productManager.updateProduct(
            product.toBrandProductUpdate().copy(
                customizations = listOf(ProductCustomization(token = customizationToken, active = false)),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::customizations)
                    .build(),
            ),
        )

        assertThat(loadLeadTime(productToken)).isNull()
        assertThat(loadLeadTime(productToken, includeDeleted = true)!!.deleted).isTrue()
    }

    private fun persistedCustomizationFieldNames(productToken: String): List<String?> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken.toToken())
                .getCustomizationsIncludingInactive()
                .map { it.fieldName }
        }
    }

    private fun productOptionVersions(productToken: String): Map<String, Long> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken.toToken())
                .getNonDeletedOptions()
                .associate { it.token.id to it.version }
        }
    }

    private fun loadLeadTime(productToken: Token<PRODUCT>, includeDeleted: Boolean = false) =
        transactor.callPrimaryReadOnly { session ->
            ProductLeadTimeQueries.findByProductToken(session, productToken, includeDeleted)
        }
}

private const val INSTRUCTIONS = "Up to ten letters"
private const val STORED_INSTRUCTIONS = "Up to five letters"
private const val PRODUCT_MIN_ORDER_QUANTITY = 6L
private const val PRODUCT_IDEMPOTENCE_TOKEN = "product-idempotence-token"
private const val OVER_MAXIMUM_RETAIL_WHOLESALE_PRICE_CENTS = 50_000_000_00L
private const val UNDOWNLOADABLE_IMAGE_URL = "http://localhost:8080/wp-content/uploads/prod_appl.jpg"
private const val NEW_OPTION_IMAGE_URL = "https://cdn.shopify.com/s/files/variant.png"
private const val NEW_OPTION_IDEMPOTENCE_TOKEN = "new-option-idempotence-token"
private const val OTHER_NEW_OPTION_IDEMPOTENCE_TOKEN = "other-new-option-idempotence-token"
private val LETTER_VARIATION_MAP = ProductVariationMap(
    entries = listOf(
        ProductVariationMap.Entry(
            name = "letter",
            entryValues = listOf("A", "B", "C").map { ProductVariationMap.Entry.Value(value_ = it) },
        ),
    ),
)
private val OPTIONS_AND_VARIATION_MAP_MASK = FieldMaskBuilder<BrandProductUpdate>()
    .add(BrandProductUpdate::options)
    .add(BrandProductUpdate::variationMap)
    .build()

private fun Product.customizationsV2(): ProductCustomizationsV2 =
    ProductCustomizationsV2Converter.v1ToV2(customizations).customizationsV2!!

private val ZERO_CHARGE = ProductCustomizationAdditionalCharge(
    geoConstraint = USA_GEOCONSTRAINT,
    additionalCharge = moneyOf(0, USD),
)
private val FIVE_DOLLAR_CHARGE = ProductCustomizationAdditionalCharge(
    geoConstraint = USA_GEOCONSTRAINT,
    additionalCharge = moneyOf(5_00, USD),
)
private val BRAND_PORTAL_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
)
