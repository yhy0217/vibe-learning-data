package com.faire.product

import com.faire.address.Country
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.catalog.FakeBrandCatalogCurrencyProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.context_panel.SingleProductSection
import com.faire.core.context_panel.SingleProductSection.ProductDetails
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.MergedResourceBundleCacheResetter
import com.faire.core.localization.RealBrandPreviewLocales
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.TestUserSessionLocationModule
import com.faire.core.session.seedMap
import com.faire.localization.DoubleFormatter
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariation
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val PRODUCT_NAME = "Kale Soup"
private const val PRODUCT_DESCRIPTION =
    "Experience the joy of nourishing your body with our ready-to-eat vegan Kale Soup"
private const val HERO_IMAGE_URL = "https://images.com/product"
private const val BRAND_PRODUCT_PAGE_URL = "https://www.faire.com/brand-portal/my-shop/products/p_token"
private const val RETAILER_PRODUCT_PAGE_URL = "https://www.faire.com/product/p_token"
private const val SKU_123 = "sku123"
private const val SKU_456 = "sku456"
private const val GTIN = "00614141453245"
private const val INGREDIENTS = "Apple, cherry"

@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
internal class SingleProductContextPanelAssemblerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(
            SeededLocaleKeyModule,
            TestUserSessionLocationModule,
            TestActionScopedCurrencyLocaleKeyModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<MoneyChanger>().to<FakeMoneyChanger>()
                    bind<BrandCatalogCurrencyProvider>().to<FakeBrandCatalogCurrencyProvider>()
                    bind<BrandPreviewLocales>().to<RealBrandPreviewLocales>()
                    bind<MeasurementFormatter>().asEagerSingleton()
                    bind<MoneyFormatter>().asEagerSingleton()
                    bind<DoubleFormatter>().asEagerSingleton()
                    bind<ProductOptionPriceProvider>().asEagerSingleton()
                    bind<GeoSpecificPriceRetriever>().asEagerSingleton()
                    bind<GeoSpecificPricing>().asEagerSingleton()
                    bind<BrandPreviewInformationProvider>().asEagerSingleton()
                    bind<MergedResourceBundleCacheResetter>().asEagerSingleton()
                }
            },
        )
        .withClassUnderTest(SingleProductContextPanelAssembler::class)
        .addOverrideModules(StringTranslatorModule)
        .build()

    @Inject
    private lateinit var assembler: SingleProductContextPanelAssembler

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScope: ActionScope

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `returns basic product fields and supplied product page url`() {
        val product = productWithoutOptions()
        with(panelFor(product, productPageUrl = BRAND_PRODUCT_PAGE_URL)) {
            assertThat(token).isEqualTo(product.token)
            assertThat(title).isEqualTo(PRODUCT_NAME)
            assertThat(description).isEqualTo(PRODUCT_DESCRIPTION)
            assertThat(imageUrl).isEqualTo(HERO_IMAGE_URL)
            assertThat(inventoryStatusText).isNull()
            assertThat(details).isEmpty()
            assertThat(productPageUrl).isEqualTo(BRAND_PRODUCT_PAGE_URL)
        }
        assertThat(panelFor(product, productPageUrl = RETAILER_PRODUCT_PAGE_URL).productPageUrl)
            .isEqualTo(RETAILER_PRODUCT_PAGE_URL)
    }

    @Test
    fun `uses localized name and description from the product proto`() {
        val product = productWithoutOptions().copy(
            name = "fr:$PRODUCT_NAME",
            description = "fr:$PRODUCT_DESCRIPTION",
        )
        with(panelFor(product)) {
            assertThat(title).isEqualTo("fr:$PRODUCT_NAME")
            assertThat(description).isEqualTo("fr:$PRODUCT_DESCRIPTION")
        }
    }

    @Test
    fun `displays product details for product without options`() {
        val product = productWithoutOptions(
            madeInCountry = Country.FRA.name,
            option = defaultOption(
                measurements = Measurements(weight = 0.1, massUnit = MassUnit.POUNDS),
                brandCode = SKU_123,
                gtin = GTIN,
            ),
        )
        assertThat(panelFor(product).details).containsExactly(
            ProductDetails("Made in", "France"),
            ProductDetails("Weight", "0.1 lb"),
            ProductDetails("SKU", SKU_123),
            ProductDetails("GTIN", GTIN),
        )

        inLocale(FRENCH) {
            assertThat(panelFor(product).details).containsExactly(
                ProductDetails(
                    name = stringTranslator.get(FRENCH, "context_panel.single_product.product_details.made_in"),
                    value_ = stringTranslator.get(FRENCH, "location.region.country.name.fra"),
                ),
                ProductDetails(
                    name = stringTranslator.get(FRENCH, "context_panel.single_product.product_details.weight"),
                    value_ = stringTranslator.get(FRENCH, "measurements.weight_pounds", "0,1"),
                ),
                ProductDetails(
                    stringTranslator.get(FRENCH, "context_panel.single_product.product_details.sku"),
                    SKU_123,
                ),
                ProductDetails(
                    name = stringTranslator.get(FRENCH, "context_panel.single_product.product_details.gtin"),
                    value_ = GTIN,
                ),
            )
        }
    }

    @Test
    fun `displays product details for product with options`() {
        val singleSkuProduct = sizeOptionsProduct(
            madeInCountry = Country.FRA.name,
            options = listOf(
                sizeOption("S", brandCode = SKU_123),
                sizeOption("M", brandCode = SKU_123),
            ),
        )
        assertThat(panelFor(singleSkuProduct).details).containsExactly(
            ProductDetails("Made in", "France"),
            ProductDetails("SKU", SKU_123),
        )

        val multiSkuProduct = sizeOptionsProduct(
            options = listOf(
                sizeOption("S", brandCode = SKU_123),
                sizeOption("M", brandCode = SKU_456),
            ),
        )
        assertThat(panelFor(multiSkuProduct).details).contains(
            ProductDetails("SKU", "Multiple"),
        )
        inLocale(FRENCH) {
            assertThat(panelFor(multiSkuProduct).details).contains(
                ProductDetails(
                    name = stringTranslator.get(FRENCH, "context_panel.single_product.product_details.sku"),
                    value_ = stringTranslator.get(FRENCH, "context_panel.single_product.product_details.multiple"),
                ),
            )
        }
    }

    @Test
    fun `displays variants as subsections for product with options`() {
        val oneVariantProduct = sizeOptionsProduct(
            options = listOf(sizeOption("S"), sizeOption("M")),
        )
        assertThat(panelFor(oneVariantProduct).subsections).containsExactly(
            SingleProductSection.Subsection("Size", "S, M"),
        )

        val multiVariantProduct = Product(
            token = productToken.id,
            name = PRODUCT_NAME,
            options = listOf(
                optionWithVariations(
                    ProductVariation("Color", "Blue"),
                    ProductVariation("Size", "S"),
                    ProductVariation("Style", "Retro"),
                ),
                optionWithVariations(
                    ProductVariation("Color", "Red"),
                    ProductVariation("Size", "S"),
                    ProductVariation("Style", "Modern"),
                ),
                optionWithVariations(
                    ProductVariation("Color", "Purple"),
                    ProductVariation("Size", "M"),
                    ProductVariation("Style", "Retro"),
                ),
            ),
        )
        assertThat(panelFor(multiVariantProduct).subsections).containsExactly(
            SingleProductSection.Subsection("Color", "Blue, Red, Purple"),
            SingleProductSection.Subsection("Size", "S, M"),
            SingleProductSection.Subsection("Style", "Retro, Modern"),
        )
        assertThat(
            panelFor(
                multiVariantProduct.copy(
                    options = listOf(
                        optionWithVariations(
                            ProductVariation("fr:Color", "fr:Blue"),
                            ProductVariation("fr:Size", "fr:S"),
                            ProductVariation("fr:Style", "fr:Retro"),
                        ),
                        optionWithVariations(
                            ProductVariation("fr:Color", "fr:Red"),
                            ProductVariation("fr:Size", "fr:S"),
                            ProductVariation("fr:Style", "fr:Modern"),
                        ),
                        optionWithVariations(
                            ProductVariation("fr:Color", "fr:Purple"),
                            ProductVariation("fr:Size", "fr:M"),
                            ProductVariation("fr:Style", "fr:Retro"),
                        ),
                    ),
                ),
            ).subsections,
        ).containsExactly(
            SingleProductSection.Subsection("fr:Color", "fr:Blue, fr:Red, fr:Purple"),
            SingleProductSection.Subsection("fr:Size", "fr:S, fr:M"),
            SingleProductSection.Subsection("fr:Style", "fr:Retro, fr:Modern"),
        )
    }

    @Test
    fun `displays prepacks as subsections for prepack product`() {
        val product = sizeOptionsProduct(
            options = listOf(sizeOption("S"), sizeOption("M"), sizeOption("L")),
        )
        val firstPrepack = ProductCollection(description = "1-2-1; S-L")
        assertThat(panelFor(product, prePacks = listOf(firstPrepack)).subsections).containsExactly(
            SingleProductSection.Subsection("Prepacks", "1-2-1; S-L"),
            SingleProductSection.Subsection("Size", "S, M, L"),
        )

        val prepacks = listOf(firstPrepack, ProductCollection(description = "2-2-2; S-L"))
        assertThat(panelFor(product, prePacks = prepacks).subsections).containsExactly(
            SingleProductSection.Subsection("Prepacks", "1-2-1; S-L, 2-2-2; S-L"),
            SingleProductSection.Subsection("Size", "S, M, L"),
        )
        inLocale(FRENCH) {
            assertThat(panelFor(product, prePacks = prepacks).subsections).containsExactly(
                SingleProductSection.Subsection(
                    title = stringTranslator.get(FRENCH, "context_panel.single_product.subsection.prepacks"),
                    content = "1-2-1; S-L, 2-2-2; S-L",
                ),
                SingleProductSection.Subsection("Size", "S, M, L"),
            )
        }
    }

    @Test
    fun `displays price for product without options`() {
        val product = productWithoutOptions(
            option = defaultOption(prices = listOf(buildUsaPrice(10_00L, 20_00L), buildEuropePrice(12_00L, 22_00L))),
        )
        with(panelFor(product, retailerCountry = Country.USA)) {
            assertThat(retailPrice).isEqualTo("MSRP $20.00")
            assertThat(wholesalePrice).isEqualTo("$10.00")
        }
        with(panelFor(product, retailerCountry = Country.FRA)) {
            assertThat(retailPrice).isEqualTo("MSRP €22.00")
            assertThat(wholesalePrice).isEqualTo("€12.00")
        }
    }

    @Test
    fun `omits prices when product without options has no matching geo price`() {
        val product = productWithoutOptions(
            option = defaultOption(prices = listOf(buildEuropePrice(12_00L, 22_00L))),
        )
        with(panelFor(product, retailerCountry = Country.USA)) {
            assertThat(token).isEqualTo(product.token)
            assertThat(title).isEqualTo(PRODUCT_NAME)
            assertThat(retailPrice).isNull()
            assertThat(wholesalePrice).isNull()
        }
    }

    @Test
    fun `omits prices when product with options has no matching geo price`() {
        val product = sizeOptionsProduct(
            options = listOf(
                sizeOption("S", prices = listOf()),
                sizeOption("M", prices = listOf()),
            ),
        )
        with(panelFor(product, retailerCountry = Country.USA)) {
            assertThat(token).isEqualTo(product.token)
            assertThat(title).isEqualTo(PRODUCT_NAME)
            assertThat(retailPrice).isNull()
            assertThat(wholesalePrice).isNull()
        }
    }

    @Test
    fun `displays price or price range for product with options`() {
        val samePriceProduct = sizeOptionsProduct(
            options = listOf(
                sizeOption("S", prices = listOf(buildUsaPrice(10_00L, 20_00L))),
                sizeOption("M", prices = listOf(buildUsaPrice(10_00L, 20_00L))),
            ),
        )
        with(panelFor(samePriceProduct, retailerCountry = Country.USA)) {
            assertThat(retailPrice).isEqualTo("MSRP $20.00")
            assertThat(wholesalePrice).isEqualTo("$10.00")
        }

        val rangedProduct = sizeOptionsProduct(
            options = listOf(
                sizeOption(
                    "S",
                    prices = listOf(buildUsaPrice(10_00L, 20_00L), buildEuropePrice(12_00L, 22_00L)),
                ),
                sizeOption(
                    "M",
                    prices = listOf(buildUsaPrice(15_00L, 25_00L), buildEuropePrice(17_00L, 24_00L)),
                ),
                sizeOption(
                    "L",
                    prices = listOf(buildUsaPrice(22_00L, 32_00L), buildEuropePrice(24_00L, 34_00L)),
                ),
            ),
        )
        with(panelFor(rangedProduct, retailerCountry = Country.USA)) {
            assertThat(retailPrice).isEqualTo("MSRP $20.00-$32.00")
            assertThat(wholesalePrice).isEqualTo("$10.00-$22.00")
        }
        with(panelFor(rangedProduct, retailerCountry = Country.FRA)) {
            assertThat(retailPrice).isEqualTo("MSRP €22.00-€34.00")
            assertThat(wholesalePrice).isEqualTo("€12.00-€24.00")
        }
    }

    @Test
    fun `displays inventory text only for product without options when inventory is tracked`() {
        val productWithoutOptions = productWithoutOptions()
        val productWithOptions = sizeOptionsProduct()
        val trackedQuantity = InventoryQuantity.Quantity(10L)

        assertThat(panelFor(productWithoutOptions).inventoryStatusText).isNull()
        assertThat(
            panelFor(productWithoutOptions, defaultOptionAvailableQuantity = InventoryQuantity.Untracked)
                .inventoryStatusText,
        ).isNull()
        assertThat(panelFor(productWithOptions, defaultOptionAvailableQuantity = trackedQuantity).inventoryStatusText)
            .isNull()
        assertThat(panelFor(productWithoutOptions, defaultOptionAvailableQuantity = trackedQuantity).inventoryStatusText)
            .isEqualTo("10 available")
    }

    @Test
    fun `displays ingredients only for product without options`() {
        val ingredientsToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        settingsMutator.writeSingleValue(INGREDIENTS_ATTRIBUTE_TOKEN, ingredientsToken)
        val languageToken = Token.generate<TAXONOMY_ATTRIBUTE>()

        val product = productWithoutOptions(
            attributeValues = listOf(
                stringAttribute(ingredientsToken, "Ingredients", INGREDIENTS),
                stringAttribute(languageToken, "Language", "German"),
            ),
        )
        assertThat(panelFor(product).subsections).containsExactly(
            SingleProductSection.Subsection("Ingredients", INGREDIENTS),
        )

        val productWithOptions = sizeOptionsProduct(
            attributeValues = listOf(stringAttribute(ingredientsToken, "Ingredients", "Grape")),
        )
        assertThat(panelFor(productWithOptions).subsections).doesNotContain(
            SingleProductSection.Subsection("Ingredients", "Grape"),
        )

        val translatedProduct = product.copy(
            attributeValues = listOf(
                stringAttribute(ingredientsToken, "fr:Ingredients", "fr:$INGREDIENTS"),
            ),
        )
        assertThat(panelFor(translatedProduct).subsections).containsExactly(
            SingleProductSection.Subsection("fr:Ingredients", "fr:$INGREDIENTS"),
        )
    }

    private fun panelFor(
        product: Product,
        prePacks: List<ProductCollection> = listOf(),
        defaultOptionAvailableQuantity: InventoryQuantity? = null,
        retailerCountry: Country? = null,
        productPageUrl: String = BRAND_PRODUCT_PAGE_URL,
    ): SingleProductSection {
        val assemble = {
            assembler.assemble(
                product = product,
                prePacks = prePacks,
                defaultOptionAvailableQuantity = defaultOptionAvailableQuantity,
                retailerCountry = retailerCountry,
                productPageUrl = productPageUrl,
            )
        }
        return if (actionScope.inScope()) {
            assemble()
        } else {
            actionScope.create(ENGLISH.seedMap()).inScope(assemble)
        }
    }

    private fun inLocale(localeKey: LocaleKey, block: () -> Unit) {
        actionScope.create(localeKey.seedMap()).inScope(block)
    }

    private fun productWithoutOptions(
        madeInCountry: String? = null,
        option: ProductOption = defaultOption(),
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): Product = Product(
        token = productToken.id,
        name = PRODUCT_NAME,
        description = PRODUCT_DESCRIPTION,
        images = listOf(Image(url = HERO_IMAGE_URL, type = Image.Type.HERO)),
        madeInCountry = madeInCountry,
        options = listOf(option),
        attributeValues = attributeValues,
    )

    private fun sizeOptionsProduct(
        madeInCountry: String? = null,
        options: List<ProductOption> = listOf(sizeOption("S"), sizeOption("M")),
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): Product = Product(
        token = productToken.id,
        name = PRODUCT_NAME,
        madeInCountry = madeInCountry,
        options = options,
        attributeValues = attributeValues,
    )

    private fun defaultOption(
        measurements: Measurements? = null,
        brandCode: String? = null,
        gtin: String? = null,
        prices: List<ProductOption.Price> = listOf(),
    ): ProductOption = ProductOption(
        token = Token.generate<PRODUCT_OPTION>().id,
        brandToken = brandToken.id,
        measurements = measurements,
        brandCode = brandCode,
        gtin = gtin,
        prices = prices,
    )

    private fun sizeOption(
        size: String,
        brandCode: String? = null,
        prices: List<ProductOption.Price> = listOf(),
    ): ProductOption = optionWithVariations(
        ProductVariation("Size", size),
        brandCode = brandCode,
        prices = prices,
    )

    private fun optionWithVariations(
        vararg variations: ProductVariation,
        brandCode: String? = null,
        prices: List<ProductOption.Price> = listOf(),
    ): ProductOption = ProductOption(
        token = Token.generate<PRODUCT_OPTION>().id,
        brandToken = brandToken.id,
        variations = variations.toList(),
        brandCode = brandCode,
        prices = prices,
    )

    private fun stringAttribute(
        token: Token<TAXONOMY_ATTRIBUTE>,
        name: String,
        value: String,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(token = token.id, name = name),
        values = listOf(ProductTaxonomyAttributeValue(strValue = value)),
    )
}
