package com.faire.catalogs.persistence

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductFactory
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOrderabilityCounts
import com.faire.catalogs.persistence.entities.DbCatalogProductStatesData
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionFactory
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.DbCatalogBrandTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.products.validation.service.ValidatedProductCreate
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.LocaleSpecificWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.isTranslationEqual
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.images.createImage
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.localization.TranslationSource.USER
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.inject.EntitiesModule
import com.faire.product.EntryName
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.test.RunJobs
import com.faire.yawn.YawnEntity
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

private const val PRODUCT_LATER_IMAGE_URL = "https://example.com/product-later.jpg"
private const val PRODUCT_FIRST_IMAGE_URL = "https://example.com/product-first.jpg"
private const val OPTION_HERO_IMAGE_URL = "https://example.com/option-hero.jpg"
private const val OPTION_FIRST_IMAGE_URL = "https://example.com/option-first.jpg"
private const val OPTION_SECOND_IMAGE_URL = "https://example.com/option-second.jpg"
private const val PARENT_HERO_IMAGE_URL = "https://example.com/parent-hero.jpg"
private const val VARIATION_SWATCH_IMAGE_URL = "https://example.com/variation-swatch.jpg"
private const val SIZE_VARIATION_NAME = "Size"
private const val LARGE_VARIATION_VALUE = "Large"
private const val SMALL_VARIATION_VALUE = "Small"
private const val FOR_SALE_OPTION_IMAGE_URL = "https://example.com/for-sale-option.jpg"
private const val OUT_OF_STOCK_OPTION_IMAGE_URL = "https://example.com/out-of-stock-option.jpg"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class DbCatalogProductTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        EntitiesModule(DbProductProjection::class),
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductVariationMapFactory: DbCatalogProductVariationMap.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localeSpecificWireAdapterFactory: LocaleSpecificWireAdapter.Factory

    @Inject
    private lateinit var dbProductFactory: DbCatalogProductFactory

    @Inject
    private lateinit var productCollectionFactory: DbCatalogProductCollectionFactory

    @Inject
    private lateinit var productCollectionItemFactory: DbCatalogProductCollectionItem.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    private lateinit var brand: BrandEvent

    private val productToken: Token<PRODUCT> by lazy(LazyThreadSafetyMode.NONE) {
        tokenGenerator.generateToken(PRODUCT)
    }

    private val product = ValidatedProductCreate(
        data = ValidatedProductData(
            brandToken = "",
            idempotenceToken = null,
            lifecycleState = null,
            saleState = null,
            allowSalesWhenOutOfStock = false,
            unitMultiplier = 0,
            minOrderQuantity = 0,
            perStyleMinOrderQuantity = 0,
            testerPrices = listOf(),
            name = "Test Product",
            description = null,
            shortDescription = null,
            madeInCountry = null,
            taxonomyType = null,
            variationMap = ProductVariationMap(),
            preorderable = false,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderByDate = null,
            keepActivePastOrderByDate = null,
            images = listOf(),
            customizations = listOf(),
            customizationsV2 = null,
            makerRelativePosition = null,
            makerBestSeller = null,
            translationOverrides = listOf(),
            backorderedUntilDate = null,
            createdWith = null,
            validatedOptions = listOf(),
            productInformation = listOf(),
            attributeValues = listOf(),
            merchandisingType = Product.MerchandisingType.REGULAR,
        ),
    )

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @RunJobs([TRANSLATIONS])
    @Test
    fun `toWire includes token and description`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Color", "Green")
            .setTesterPrices(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    testerPrice = moneyOf(700L, CurrencyUnit.USD),
                ),
            )
            .build(brand)

        // verify english fields match
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val message = wireAdapter.toWire(dbProduct)
            assertThat(message).isNotNull()
            assertThat(message.token).isEqualTo(product.token)
            assertThat(message.description).isEqualTo(product.description)
            assertThat(message.name).isEqualTo(product.name)
            assertThat(message.options).hasSize(1)
        }

        val localeKey = LocaleKey(Country.FRA, Language.FRA)
        val localeSpecificWireAdapter = localeSpecificWireAdapterFactory.create(localeKey)
        // take into account translation
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val message = localeSpecificWireAdapter.toWire(dbProduct)
            assertThat(message).isNotNull()
            assertThat(message.token).isEqualTo(product.token)
            assertThat(message.description).isEqualTo("fr:Some Description")
            assertThat(message.name).startsWith("fr:Some Product")
        }
    }

    @Test
    fun `toWire wires variationmap`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                ),
            )
            .setTesterPrices(
                ProductTesterPrice(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    testerPrice = moneyOf(700L, CurrencyUnit.USD),
                ),
            )
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val message = wireAdapter.toWire(dbProduct)
            with(message.variationMap!!) {
                assertThat(entries).hasSize(1)
                assertThat(entries.single().name).isEqualTo("color")
                assertThat(entries.single().entryValues).hasSize(2)
            }
        }
    }

    @Test
    fun `product image methods use product images before option images`() {
        val laterProductImage = productImage(
            url = PRODUCT_LATER_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 2,
        )
        val firstProductImage = productImage(
            url = PRODUCT_FIRST_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 1,
        )
        val optionHeroImage = productImage(
            url = OPTION_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setImages(listOf(laterProductImage, firstProductImage))
            .addProductOptions(productOptionWithImages(listOf(optionHeroImage)))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
            val firstProductImageToken = dbProduct.images.single { it.sequence == 1L }.token.id
            val laterProductImageToken = dbProduct.images.single { it.sequence == 2L }.token.id

            with(dbProduct) {
                assertThat(getBestImage()!!.token.id).isEqualTo(firstProductImageToken)
                assertThat(getWiredSortedImages(wireAdapter).map { it.token })
                    .containsExactly(firstProductImageToken, laterProductImageToken)
            }
        }
    }

    @Test
    fun `product best image falls back to option images when product has no images`() {
        val optionHeroImage = productImage(
            url = OPTION_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(listOf())
            .addProductOptions(productOptionWithImages(listOf(optionHeroImage)))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
            val optionHeroImageToken = dbProduct.getNonDeletedOptions().single().images.single().token.id

            assertThat(dbProduct.getBestImage()!!.token.id).isEqualTo(optionHeroImageToken)
        }
    }

    @Test
    fun `product best image prefers a for-sale option's image over an out-of-stock option's hero image`() {
        val forSaleOptionImage = productImage(
            url = FOR_SALE_OPTION_IMAGE_URL,
            type = Image.Type.PRODUCT_OPTION,
            sequence = 0,
        )
        val outOfStockOptionImage = productImage(
            url = OUT_OF_STOCK_OPTION_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(listOf())
            .addProductOptions(
                productOptionWithImages(listOf(forSaleOptionImage), variationValue = LARGE_VARIATION_VALUE),
                productOptionWithImages(listOf(outOfStockOptionImage), variationValue = SMALL_VARIATION_VALUE),
            )
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
            val options = dbProduct.getNonDeletedOptions()
            val forSaleOption = options.single { it.images.any { image -> image.url == FOR_SALE_OPTION_IMAGE_URL } }
            val outOfStockOption = options.single { it.images.any { image -> image.url == OUT_OF_STOCK_OPTION_IMAGE_URL } }
            forSaleOption.states.setForSale()
            outOfStockOption.states.publishWithSalesPaused()

            assertThat(dbProduct.getBestImage()!!.url).isEqualTo(FOR_SALE_OPTION_IMAGE_URL)
        }
    }

    @Test
    fun `product best image falls back to an out-of-stock option's image when no for-sale option has one`() {
        val outOfStockOptionImage = productImage(
            url = OUT_OF_STOCK_OPTION_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(listOf())
            .addProductOptions(
                productOptionWithImages(listOf(), variationValue = LARGE_VARIATION_VALUE),
                productOptionWithImages(listOf(outOfStockOptionImage), variationValue = SMALL_VARIATION_VALUE),
            )
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
            val options = dbProduct.getNonDeletedOptions()
            val forSaleOptionWithoutImage = options.single { it.images.isEmpty() }
            val outOfStockOption = options.single { it.images.any { image -> image.url == OUT_OF_STOCK_OPTION_IMAGE_URL } }
            forSaleOptionWithoutImage.states.setForSale()
            outOfStockOption.states.publishWithSalesPaused()

            assertThat(dbProduct.getBestImage()!!.url).isEqualTo(OUT_OF_STOCK_OPTION_IMAGE_URL)
        }
    }

    @Test
    fun `product option image methods prefer option images over parent product images`() {
        val parentHeroImage = productImage(
            url = PARENT_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val laterOptionImage = productImage(
            url = OPTION_SECOND_IMAGE_URL,
            type = Image.Type.PRODUCT_OPTION,
            sequence = 2,
        )
        val firstOptionImage = productImage(
            url = OPTION_FIRST_IMAGE_URL,
            type = Image.Type.PRODUCT_OPTION,
            sequence = 1,
        )
        val product = productBuilderProvider.get()
            .setImages(listOf(parentHeroImage))
            .addProductOptions(productOptionWithImages(listOf(laterOptionImage, firstOptionImage)))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
                .getNonDeletedOptions()
                .single()
            val firstOptionImageToken = dbProductOption.images.single { it.sequence == 1L }.token.id
            val laterOptionImageToken = dbProductOption.images.single { it.sequence == 2L }.token.id

            with(dbProductOption) {
                assertThat(getBestImageToDisplay()!!.token.id).isEqualTo(firstOptionImageToken)
                assertThat(getWiredBestImage(wireAdapter)!!.token).isEqualTo(firstOptionImageToken)
                assertThat(getWiredProductOptionBestImage(wireAdapter)!!.token).isEqualTo(firstOptionImageToken)
                assertThat(getWiredSortedImages(wireAdapter).map { it.token })
                    .containsExactly(firstOptionImageToken, laterOptionImageToken)
            }
        }
    }

    @Test
    fun `product option best image does not fall back to parent product images`() {
        val parentHeroImage = productImage(
            url = PARENT_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setImages(listOf(parentHeroImage))
            .addProductOptions(productOptionWithImages(images = listOf()))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken<PRODUCT>())
            val dbProductOption = dbProduct.getNonDeletedOptions().single()
            val parentHeroImageToken = dbProduct.images.single().token.id

            with(dbProductOption) {
                assertThat(getBestImageToDisplay()!!.token.id).isEqualTo(parentHeroImageToken)
                assertThat(getWiredBestImage(wireAdapter)!!.token).isEqualTo(parentHeroImageToken)
                assertThat(getWiredProductOptionBestImage(wireAdapter)).isNull()
            }
        }
    }

    @Test
    fun `prepack item image prefers product type option image over product option image`() {
        val parentImage = productImage(
            url = PARENT_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val productOptionImage = productImage(
            url = OPTION_FIRST_IMAGE_URL,
            type = Image.Type.PRODUCT_OPTION,
            sequence = 1,
        )
        val productImage = productImage(
            url = OPTION_SECOND_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 2,
        )
        val product = productBuilderProvider.get()
            .setImages(listOf(parentImage))
            .addProductOptions(productOptionWithImages(listOf(productOptionImage, productImage)))
            .build(brand)

        val prepackItemImage = createPrepackItemWireImage(
            productOptionToken = product.options.single().token!!.toToken(),
        )

        assertThat(prepackItemImage!!.url).isEqualTo(OPTION_SECOND_IMAGE_URL)
    }

    @Test
    fun `prepack item image falls back to sibling option image through product image fallback`() {
        val siblingOptionImage = productImage(
            url = OPTION_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 1,
        )
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(listOf())
            .addProductOptions(
                productOptionWithImages(images = listOf(), variationValue = "Selected"),
                productOptionWithImages(images = listOf(siblingOptionImage), variationValue = "Sibling"),
            )
            .build(brand)

        val prepackItemImage = createPrepackItemWireImage(
            productOptionToken = product.options.first().token!!.toToken(),
        )

        assertThat(prepackItemImage!!.url).isEqualTo(OPTION_HERO_IMAGE_URL)
    }

    @Test
    fun `product variation map factory creates full maps`() {
        val imageToken = serviceEventFixture.createImage(
            image = Image(
                type = Image.Type.PRODUCT,
                url = VARIATION_SWATCH_IMAGE_URL,
                width = 100L,
                height = 100L,
            ),
        ).token

        transactor.callPrimary { session ->
            val productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT)
            val brandToken = tokenGenerator.generateToken<BRAND>(BRAND)
            val dbProductVariationMap = dbProductVariationMapFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                variationMap = ValidatedProductVariationMap(
                    entries = listOf(
                        ValidatedProductVariationMap.Entry(
                            name = EntryName("color"),
                            type = ProductVariationType.COLOR,
                            values = listOf(
                                ValidatedProductVariationMap.Entry.Value(
                                    value = "rouge",
                                    imageToken = imageToken,
                                ),
                                ValidatedProductVariationMap.Entry.Value(
                                    value = "bleu",
                                    imageToken = null,
                                ),
                            ),
                        ),
                    ),
                ),
                localeKey = LocaleKey.FRENCH,
            )

            assertThat(dbProductVariationMap.product).isNull()
            assertThat(dbProductVariationMap.productToken).isEqualTo(productToken)
            assertThat(dbProductVariationMap.entries).singleElement().satisfies { dbEntry ->
                assertThat(dbEntry.name.isRawNameEqual("color")).isTrue()
                assertThat(dbEntry.nameLocalizableStringId).isNotNull()
                assertThat(dbEntry.getEntryEvent(wireAdapter).nameLocalizableStringId)
                    .isEqualTo(dbEntry.nameLocalizableStringId)
                assertThat(dbEntry.localizedData.single { it.localeKey == LocaleKey.FRENCH }).satisfies { dbLocalizedData ->
                    assertThat(dbLocalizedData.localeKey).isEqualTo(LocaleKey.FRENCH)
                    assertThat(dbLocalizedData.nameTranslation)
                        .isTranslationEqual(text = "color", state = TRANSLATED, source = USER)
                }

                assertThat(dbEntry.valueEntries).hasSize(2)
                assertThat(dbEntry.valueEntries.single { it.value == "rouge" }).satisfies { dbValueEntry ->
                    assertThat(dbValueEntry.orderIndex).isEqualTo(0)
                    assertThat(dbValueEntry.images).singleElement().satisfies { dbImage ->
                        assertThat(dbImage.token).isEqualTo(imageToken)
                    }
                    assertThat(dbValueEntry.getWiredImages(wireAdapter).map { it.token })
                        .containsExactly(imageToken.id)
                    assertThat(dbValueEntry.valueLocalizableStringId).isNotNull()
                    with(dbValueEntry.getValueEvent(wireAdapter)) {
                        assertThat(value).isEqualTo("rouge")
                        assertThat(valueLocalizableStringId).isEqualTo(dbValueEntry.valueLocalizableStringId)
                        assertThat(orderIndex).isEqualTo(0)
                        assertThat(images.map { it.token }).containsExactly(imageToken.id)
                    }
                    assertThat(dbValueEntry.localizedData.single { it.localeKey == LocaleKey.FRENCH }).satisfies { dbLocalizedData ->
                        assertThat(dbLocalizedData.localeKey).isEqualTo(LocaleKey.FRENCH)
                        assertThat(dbLocalizedData.valueTranslation)
                            .isTranslationEqual(text = "rouge", state = TRANSLATED, source = USER)
                    }
                }

                assertThat(dbEntry.valueEntries.single { it.value == "bleu" }).satisfies { dbValueEntry ->
                    assertThat(dbValueEntry.orderIndex).isEqualTo(1)
                    assertThat(dbValueEntry.images).isEmpty()
                    assertThat(dbValueEntry.localizedData.single { it.localeKey == LocaleKey.FRENCH })
                        .satisfies { dbLocalizedData ->
                            assertThat(dbLocalizedData.localeKey).isEqualTo(LocaleKey.FRENCH)
                            assertThat(dbLocalizedData.valueTranslation)
                                .isTranslationEqual(text = "bleu", state = TRANSLATED, source = USER)
                        }
                }
            }
        }
    }

    @Test
    fun store() {
        transactor.callPrimary { session ->
            val dbVariationMap = createEmptyVariationMapForProduct(session)

            val dbProduct =
                dbProductFactory.create(session, brand.token, dbVariationMap, productToken, product, ENGLISH)

            // verify that the token in [product.newProductToken] is the same as the one in the database
            assertThat(dbProduct.token).isEqualTo(productToken)

            val redProductOption = BrandProductOptionUpdate(
                variations = listOf(ProductVariation("color", "Red")),
                prices = listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(1_00L, "USD"),
                        retailPrice = moneyOf(2_00L, "USD"),
                    ),
                ),
            )
            val red = dbProductOptionFactory.create(session, dbProduct, redProductOption)
            val blueProductOption = BrandProductOptionUpdate(
                variations = listOf(ProductVariation("color", "Blue")),
                prices = listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(1_00L, "USD"),
                        retailPrice = moneyOf(2_00L, "USD"),
                    ),
                ),
            )
            val blue = dbProductOptionFactory.create(session, dbProduct, blueProductOption)

            dbProduct.addOption(red)
            dbProduct.addOption(blue)

            session.save(dbProduct)
        }

        transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val brandId = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogBrandTable)
                    .uniqueResult()!!
                    .id
            }
            with(product) {
                assertThat(createdAt).isNotNull()
                assertThat(updatedAt).isNotNull()
                assertThat(brandId).isEqualTo(brandId)
                assertThat(getUntranslatedName()).isEqualTo("Test Product")
                assertThat(states.state).isEqualTo(Product.State.NOT_FOR_SALE)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
            }

            val options = product.optionsIncludingDeleted
            assertThat(options).hasSize(2)
            for (option in options) {
                assertThat(option.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
                assertThat(option.states.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
            }
        }
    }

    @Test
    fun `deleted products can be reactivated`() {
        val brand = brandBuilderProvider.get().build()
        transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            dbProduct.delete()

            assertThat(dbProduct.states.isDeleted).isTrue()
            assertThat(dbProduct.states.isForSale).isFalse()
            assertThat(dbProduct.states.isSalesPaused).isFalse()
            assertThat(dbProduct.states.isUnPublished).isFalse()

            dbProduct.setPublishedAndForSale(clock.currentDateTime())

            assertThat(dbProduct.states.isDeleted).isFalse()
            assertThat(dbProduct.states.isForSale).isTrue()
            assertThat(dbProduct.states.isSalesPaused).isFalse()
            assertThat(dbProduct.states.isUnPublished).isFalse()
        }
    }

    @Test
    fun `products save with new states and return old ones, correctly setting firstPurchasableAt`() {
        val brand = brandBuilderProvider.get().build()
        transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            val forSaleTime = clock.currentDateTime()
            dbProduct.setPublishedAndForSale(clock.currentDateTime())
            assertThat(dbProduct.states.isForSale).isTrue()
            assertThat(dbProduct.states.isSalesPaused).isFalse()
            assertThat(dbProduct.states.isUnPublished).isFalse()
            assertThat(dbProduct.states.isDeleted).isFalse()
            assertThat(dbProduct.firstPurchasableAt).isEqualTo(forSaleTime)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
            val dbState = session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addEq(product.id, dbProduct.id)
                project(product.states.state)
            }.uniqueResult()!!
            assertThat(dbState).isEqualTo(Product.State.FOR_SALE)

            clock.advance(1, TimeUnit.DAYS)

            dbProduct.states.unPublish()
            assertThat(dbProduct.states.isForSale).isFalse()
            assertThat(dbProduct.states.isSalesPaused).isFalse()
            assertThat(dbProduct.states.isUnPublished).isTrue()
            assertThat(dbProduct.states.isDeleted).isFalse()
            assertThat(dbProduct.firstPurchasableAt).isEqualTo(forSaleTime)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
            val dbState2 = session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addEq(product.id, dbProduct.id)
                project(product.states.state)
            }.uniqueResult()!!
            assertThat(dbState2).isEqualTo(Product.State.NOT_FOR_SALE)

            val nowPlus3Days = clock.currentDateTime().plusDays(3)
            dbProduct.states.setPublishedAndSalesPaused(clock, nowPlus3Days)
            assertThat(dbProduct.firstPurchasableAt).isEqualTo(forSaleTime)
            assertThat(dbProduct.states.isForSale).isFalse()
            assertThat(dbProduct.states.isSalesPaused).isTrue()
            assertThat(dbProduct.states.isUnPublished).isFalse()
            assertThat(dbProduct.states.isDeleted).isFalse()
            assertThat(dbProduct.states.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(dbProduct.states.backorderedUntilDate).isEqualTo(nowPlus3Days)
            val dbState3 = session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addEq(product.id, dbProduct.id)
                project(product.states.state)
            }.uniqueResult()!!
            assertThat(dbState3).isEqualTo(Product.State.SALES_PAUSED)

            clock.advance(5, TimeUnit.DAYS)
            dbProduct.states.setPublishedAndSalesPaused(clock, nowPlus3Days) // now in the past
            assertThat(dbProduct.states.isForSale).isFalse()
            assertThat(dbProduct.states.isSalesPaused).isTrue()
            assertThat(dbProduct.states.isUnPublished).isFalse()
            assertThat(dbProduct.states.isDeleted).isFalse()
            assertThat(dbProduct.states.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(dbProduct.states.backorderedUntilDate).isNull()
            val dbState4 = session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addEq(product.id, dbProduct.id)
                project(product.states.state)
            }.uniqueResult()!!
            assertThat(dbState4).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `deleted products delete options`() {
        val brand = brandBuilderProvider.get().build()
        transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            dbProduct.delete()

            assertThat(dbProduct.states.state).isEqualTo(Product.State.DELETED)
            assertThat(dbProduct.states.lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            assertThat(dbProduct.firstPurchasableAt).isNull()

            assertThat(dbProduct.states.isDeleted).isTrue()
            assertThat(dbProduct.states.isForSale).isFalse()
            assertThat(dbProduct.states.isSalesPaused).isFalse()
            assertThat(dbProduct.states.isUnPublished).isFalse()

            assertThat(dbProduct.optionsIncludingDeleted).allMatch { it.states.isDeleted }
        }
    }

    @Test
    fun `create and read DbProductOrderabilityCounts`() {
        val brand = brandBuilderProvider.get().build()
        val productOrderabilityCounts = transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            val dbProductOrderabilityCounts = DbCatalogProductOrderabilityCounts.create(
                session = session,
                brandToken = brand.token,
                productToken = dbProduct.token,
                preorderableOptionsCount = 5, // random number
                immediatelyOrderableOptionsCount = 5, // random number
            )

            wireAdapter.toWire(dbProductOrderabilityCounts)
        }

        assertThat(productOrderabilityCounts.preorderableOptionsCount).isEqualTo(5)
        assertThat(productOrderabilityCounts.immediatelyOrderableOptionsCount).isEqualTo(5)
    }

    @Test
    fun `setting lifecycle state to DRAFT or UNPUBLISHED causes backorderedUntilDate to be null`() {
        val brand = brandBuilderProvider.get().build()
        transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            val backorderedUntilDate = clock.currentDateTime().plusDays(1)
            dbProduct.states.setPublishedAndSalesPaused(clock, backorderedUntilDate)

            assertThat(dbProduct.states.backorderedUntilDate).isEqualTo(backorderedUntilDate)

            dbProduct.states.makeDraft()
            session.flush()

            assertThat(dbProduct.states.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(dbProduct.states.backorderedUntilDate).isNull()

            dbProduct.states.setPublishedAndSalesPaused(clock, backorderedUntilDate)

            dbProduct.states.unPublish()
            assertThat(dbProduct.states.lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
            assertThat(dbProduct.states.backorderedUntilDate).isNull()
        }
    }

    @Test
    fun `read smaller product projection`() {
        val brand = brandBuilderProvider.get().build()
        val productToken = transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            assertThat(dbProduct.states.isDeleted).isFalse()
            dbProduct.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductProjection = session.createYawnCriteria(DbProductProjectionTable) { projection ->
                addEq(projection.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProductProjection.states.isDeleted).isFalse()
        }
    }

    @Test
    fun `using a projection from full entity, we can make immediately reflect updates`() {
        val brand = brandBuilderProvider.get().build()
        transactor.callPrimary { session ->
            val dbProduct = dbProductFactory.create(
                session = session,
                brandToken = brand.token,
                dbVariationMap = createEmptyVariationMapForProduct(session),
                productToken = productToken,
                product = product,
                localeKey = ENGLISH,
            )

            assertThat(dbProduct.states.isDeleted).isFalse()
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.states.isDeleted).isFalse()

            dbProduct.states.delete()
            assertThat(dbProduct.states.isDeleted).isTrue()

            session.update(dbProduct)

            // since the projection is built from the `DbProduct`, we get updates instantly.
            val dbProductProjection = DbProductProjection(dbProduct)
            assertThat(dbProductProjection.states.isDeleted).isTrue()
        }
    }

    @RunJobs([TRANSLATIONS])
    @Test
    fun `produces the same localized product if dynamo and hibernate stores the same translation data`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                ),
            )
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()
        val localeKey = LocaleKey.FRENCH
        val adapter = dynamoLocalizableWireAdapterFactory.create(localeKey)

        // @RunJobs([TRANSLATIONS]) seeds Hibernate translations for every localizable field as
        // "fr:<source>" (the fake translator's convention). Mirror the exact same values into
        // Dynamo so that both stores hold identical translation data.
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = ENGLISH,
                    translation = Translation(
                        text = (if (sourceText.isNotEmpty()) "fr:$sourceText" else ""),
                        source = TranslationSource.GPT4O_2408,
                        locale = localeKey,
                        state = TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }

            for (entry in dbProduct.variationMap.entries) {
                for ((stringId, sourceText) in extractor.extract(entry)) {
                    localizationDataWriter.createOrUpdateTranslation(
                        stringId = stringId,
                        sourceText = sourceText,
                        sourceLocale = ENGLISH,
                        translation = Translation(
                            text = "fr:$sourceText",
                            source = TranslationSource.GPT4O_2408,
                            locale = localeKey,
                            state = TRANSLATED,
                            createdAt = clock.currentInstant(),
                            updatedAt = clock.currentInstant(),
                        ),
                    )
                    for (valueEntry in entry.valueEntries) {
                        for ((stringId, sourceText) in extractor.extract(valueEntry)) {
                            localizationDataWriter.createOrUpdateTranslation(
                                stringId = stringId,
                                sourceText = sourceText,
                                sourceLocale = ENGLISH,
                                translation = Translation(
                                    text = "fr:$sourceText",
                                    source = TranslationSource.GPT4O_2408,
                                    locale = localeKey,
                                    state = TRANSLATED,
                                    createdAt = clock.currentInstant(),
                                    updatedAt = clock.currentInstant(),
                                ),
                            )
                        }
                    }
                }
            }
        }

        val hibernateLocalizedProduct = transactor.callPrimary { session ->
            localeSpecificWireAdapterFactory.create(localeKey).toWire(ProductQueries.findByToken(session, productToken))
        }
        val dynamoLocalizedProduct = transactor.callPrimary { session ->
            adapter.toWire(ProductQueries.findByToken(session, productToken))
        }

        // Identical translation data in both stores must produce an identical localized product.
        assertThat(dynamoLocalizedProduct.name).isEqualTo(hibernateLocalizedProduct.name)
        assertThat(dynamoLocalizedProduct.description).isEqualTo(hibernateLocalizedProduct.description)
        assertThat(dynamoLocalizedProduct.variationMap).isEqualTo(hibernateLocalizedProduct.variationMap)
        assertThat(dynamoLocalizedProduct.options).isEqualTo(hibernateLocalizedProduct.options)
    }

    @RunJobs([TRANSLATIONS])
    @Test
    fun `localizes the product via the hibernate fallback when dynamo data is missing`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "blue"),
                ),
            )
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()
        val localeKey = LocaleKey.FRENCH
        val adapter = dynamoLocalizableWireAdapterFactory.create(localeKey)

        val hibernateLocalizedProduct = transactor.callPrimary { session ->
            localeSpecificWireAdapterFactory.create(localeKey).toWire(ProductQueries.findByToken(session, productToken))
        }
        val dynamoLocalizedProduct = transactor.callPrimary { session ->
            adapter.toWire(ProductQueries.findByToken(session, productToken))
        }

        // With no Dynamo data, the Dynamo read path must still localize via the Hibernate
        // fallback, producing the same translated product as the locale-specific adapter.
        assertThat(dynamoLocalizedProduct.name).isEqualTo(hibernateLocalizedProduct.name)
        assertThat(dynamoLocalizedProduct.description).isEqualTo(hibernateLocalizedProduct.description)
        assertThat(dynamoLocalizedProduct.variationMap).isEqualTo(hibernateLocalizedProduct.variationMap)
        assertThat(dynamoLocalizedProduct.options).isEqualTo(hibernateLocalizedProduct.options)
    }

    private fun createPrepackItemWireImage(productOptionToken: Token<PRODUCT_OPTION>): Image? {
        return transactor.callPrimary { session ->
            val dbProductCollection = productCollectionFactory.createPrepack(
                session = session,
                productCollection = ProductCollection(
                    token = Token.generate<PREPACK>().id,
                    brandToken = brand.token.id,
                    name = "Prepack",
                    state = ProductCollection.State.PUBLISHED,
                    type = ProductCollection.Type.PREPACK,
                ),
            )
            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            val dbProductCollectionItem = productCollectionItemFactory.create(
                session = session,
                collection = dbProductCollection,
                productOption = dbProductOption,
                quantity = 1L,
                ordering = null,
            )

            dbProductCollectionItem.toWire(wireAdapter).image
        }
    }

    private fun productImage(
        url: String,
        type: Image.Type?,
        sequence: Long?,
    ): Image {
        return Image(
            url = url,
            width = 100,
            height = 100,
            type = type,
            sequence = sequence,
        )
    }

    private fun productOptionWithImages(
        images: List<Image>,
        variationValue: String = LARGE_VARIATION_VALUE,
    ): ProductOption {
        return ProductOption(
            variations = listOf(
                ProductVariation(
                    name = SIZE_VARIATION_NAME,
                    value_ = variationValue,
                ),
            ),
            images = images,
        )
    }

    private fun createEmptyVariationMapForProduct(session: WriteSession): DbCatalogProductVariationMap {
        return dbProductVariationMapFactory.create(
            session = session,
            productToken = productToken,
            brandToken = brand.token,
            variationMap = ValidatedProductVariationMap(listOf()),
            localeKey = brand.catalogBuildLocaleKey ?: ENGLISH,
        )
    }
}

/**
 * Provides a small projection of just state + metadata. This is used to validate that our
 * [javax.persistence.Embeddable]-based approach will aid us in reducing query sizes.
 */
@YawnEntity
@Entity
@Table(name = "products")
@EntityListeners(ReadOnlyEntity::class)
internal class DbProductProjection() : DbTimestampedEntity() {

    @javax.persistence.Id
    override lateinit var id: Id<DbProductProjection>

    @Column(updatable = false, nullable = false)
    lateinit var token: Token<PRODUCT>

    @Column
    @Version
    var version: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbCatalogBrand

    val brandToken: Token<BRAND>
        get() = brand.token

    @Embedded
    var states: DbCatalogProductStatesData = DbCatalogProductStatesData()

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomyTypeToken",
        referencedColumnName = "token",
        nullable = true,
        updatable = false,
        insertable = false,
    )
    val taxonomyType: DbCatalogTaxonomyType? = null

    constructor(
        dbProduct: DbCatalogProduct,
    ) : this() {
        @Suppress("UNCHECKED_CAST")
        this.id = dbProduct.id as Id<DbProductProjection>
        this.token = dbProduct.token
        this.version = dbProduct.version
        this.brand = dbProduct.brand
        this.states = dbProduct.states
    }
}
