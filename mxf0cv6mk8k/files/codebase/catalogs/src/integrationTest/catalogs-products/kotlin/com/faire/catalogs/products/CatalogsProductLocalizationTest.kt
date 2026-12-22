package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry_DbLocalizedDataTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toSnakeCase
import com.faire.common.toToken
import com.faire.core.cache.LocaleSpecificWireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.copyClearedCents
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.core.localization.persistence.Translation as StoredTranslation

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsProductLocalizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var localeSpecificWireAdapterFactory: LocaleSpecificWireAdapter.Factory

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    private val frPrefix = "fr:"
    private val dynamoPrefix = "dynamo:"

    private val locales = setOf(
        LocaleKey.ENGLISH,
        LocaleKey.FRENCH,
    )

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `products data is localized`() {
        val brand = brandBuilderProvider.get().build()

        val originalProduct = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Name here",
                    fieldName = "Custom field",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .addVariations("Size", "S", "M", "L")
            .build(brand)
        val productToken = originalProduct.token!!.toToken<PRODUCT>()

        transactor.callPrimaryReadOnly { session ->
            getAndAssertTranslations(
                session = session,
                expectedProductToken = productToken,
                expectedEntityColumnName = setOf(
                    DbCatalogProduct::name.name.toSnakeCase(),
                    DbCatalogProduct::description.name.toSnakeCase(),
                    // short description is null so there's no translations.
                ),
            )
        }

        val brandUserTester = brandUserTesterFactory.signUp(brand)

        val updatedProduct = brandUserTester.updateProduct(
            originalProduct.copy(
                name = "New name",
                shortDescription = "Short description",
                description = "Some newly updated description",
            ),
        )

        transactor.callPrimary { session ->
            val dbProductTranslations = getAndAssertTranslations(
                session = session,
                expectedProductToken = productToken,
                expectedEntityColumnName = setOf(
                    DbCatalogProduct::name.name.toSnakeCase(),
                    DbCatalogProduct::description.name.toSnakeCase(),
                    DbCatalogProduct::shortDescription.name.toSnakeCase(),
                ),
            )
            val translationsByColumnName = dbProductTranslations.groupBy { it.localizableEntityColumnName }

            for (translations in translationsByColumnName.values) {
                val engText = translations.single { it.localeKey == LocaleKey.ENGLISH }.text
                val fraText = translations.single { it.localeKey == LocaleKey.FRENCH }.text

                assertThat(fraText).isEqualTo("$frPrefix$engText")
            }

            val englishWireAdapter = localeSpecificWireAdapterFactory.create(LocaleKey.ENGLISH)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val englishProduct = englishWireAdapter.toWire(dbProduct)
            assertThat(englishProduct.originalLocaleId).isEqualTo("en")

            val expectedSizeValues = listOf("S", "M", "L")
            assertThat(englishProduct.name).isEqualTo("New name")
            assertThat(englishProduct.shortDescription).isEqualTo(updatedProduct.product!!.shortDescription)
            assertThat(englishProduct.description).isEqualTo(updatedProduct.product!!.description)
            assertThat(englishProduct.customizations.single().instructions).isEqualTo("Name here")
            assertThat(englishProduct.variationMap!!.entries.single()).isEqualTo(
                ProductVariationMap.Entry(
                    name = "Size",
                    values = expectedSizeValues,
                    entryValues = expectedSizeValues.map { ProductVariationMap.Entry.Value(value_ = it, image = null) },
                    type = ProductVariationType.SIZE,
                ),
            )

            val frenchWireAdapter = localeSpecificWireAdapterFactory.create(LocaleKey.FRENCH)
            val frenchProduct = frenchWireAdapter.toWire(dbProduct)
            assertThat(frenchProduct.originalLocaleId).isEqualTo("en")

            assertThat(frenchProduct.options).hasSize(3)
            with(frenchProduct.options.single { it.name == "S" }) {
                assertThat(displayName).isEqualTo("${frPrefix}S")
                assertThat(variations).containsExactly(
                    ProductVariation("${frPrefix}Size", "${frPrefix}S", ProductVariationType.SIZE),
                )
            }
            with(frenchProduct.options.single { it.name == "M" }) {
                assertThat(displayName).isEqualTo("${frPrefix}M")
                assertThat(variations).containsExactly(
                    ProductVariation("${frPrefix}Size", "${frPrefix}M", ProductVariationType.SIZE),
                )
            }
            with(frenchProduct.options.single { it.name == "L" }) {
                assertThat(displayName).isEqualTo("${frPrefix}L")
                assertThat(variations).containsExactly(
                    ProductVariation("${frPrefix}Size", "${frPrefix}L", ProductVariationType.SIZE),
                )
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `product endpoints localize products from dynamo`() {
        val brand = brandBuilderProvider.get().build()
        val frenchBrandUser = brandUserTesterFactory.signUp(brand, LocaleKey.FRENCH)

        val createdProduct = frenchBrandUser.createProduct(
            productBuilderProvider.get().getDraftProduct(brand.token.id),
        ).product!!
        val productToken = createdProduct.token!!.toToken<PRODUCT>()
        val sourceName = transactor.callPrimaryReadOnly { session -> ProductQueries.findByToken(session, productToken).name }

        // Create warms only the locale-neutral entry; the French response is localized on read.
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.name).isEqualTo(sourceName)
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()

        seedFrenchDynamoTranslations(productToken)

        assertThat(frenchBrandUser.getProduct(productToken).name).isEqualTo("$dynamoPrefix$sourceName")

        val updatedProduct = frenchBrandUser.updateProduct(
            createdProduct.copy(name = sourceName, shortDescription = "Short description"),
        ).product!!

        assertThat(updatedProduct.name).isEqualTo("$dynamoPrefix$sourceName")
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()
        assertThat(frenchBrandUser.getProduct(productToken).name).isEqualTo("$dynamoPrefix$sourceName")
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `original product data is in french`() {
        val brand = brandBuilderProvider.get()
            .build(catalogLocaleKey = LocaleKey.FRENCH)

        val originalProduct = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Name here",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .addVariations("Size", "S", "M", "L")
            .setLocaleKey(LocaleKey.FRENCH)
            .setDescription("la description")
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val product = ProductQueries.findByToken(session, originalProduct.token!!)
            assertThat(product.description).isEqualTo("la description")
            with(product.localizedData.single { it.localeKey == LocaleKey.FRENCH }) {
                assertThat(descriptionTranslation!!.localeKey).isEqualTo(LocaleKey.FRENCH)
                assertThat(descriptionTranslation!!.text).isEqualTo("la description")
                assertThat(descriptionTranslation!!.state).isEqualTo(TRANSLATED)
            }
        }
    }

    @Test
    @RunJobs
    fun `translations are deleted when variations are`() {
        val brand = brandBuilderProvider.get().build()

        val originalProduct = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(
                    createYawnCriteria(DbCatalogTranslationTable) { translations ->
                        val ems = join(translations.entityMapping)
                        addEq(ems.entityTableName, "product_variation_map_entries")
                        addEq(ems.entityColumnName, "name")
                    }.rowCount(),
                ).isEqualTo(locales.size.toLong())
                assertThat(createYawnCriteria(DbCatalogProductVariationMapEntry_DbLocalizedDataTable).rowCount())
                    .isEqualTo(locales.size.toLong())

                assertThat(
                    createYawnCriteria(DbCatalogTranslationTable) { translations ->
                        val ems = join(translations.entityMapping)
                        addEq(ems.entityTableName, "product_variation_map_entry_values")
                        addEq(ems.entityColumnName, "value")
                    }.rowCount(),
                ).isEqualTo(3L * locales.size)
                assertThat(createYawnCriteria(DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable).rowCount())
                    .isEqualTo(3L * locales.size)
            }
        }

        val brandUserTester = brandUserTesterFactory.signUp(brand)

        brandUserTester.updateProduct(
            originalProduct.copy(
                variationMap = ProductVariationMap(),
                options = originalProduct.options.map {
                    it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)
                } + ProductOption(
                    retailPriceCents = 100_00L,
                    wholesalePriceCents = 50_00L,
                ),
            ),
        )

        // The delete took out the translation data too
        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(
                    createYawnCriteria(DbCatalogTranslationTable) { translations ->
                        val ems = join(translations.entityMapping)
                        addEq(ems.entityTableName, "product_variation_map_entries")
                        addEq(ems.entityColumnName, "name")
                    }.rowCount(),
                ).isEqualTo(0)
                assertThat(createYawnCriteria(DbCatalogProductVariationMapEntry_DbLocalizedDataTable).rowCount()).isEqualTo(0)

                assertThat(
                    createYawnCriteria(DbCatalogTranslationTable) { translations ->
                        val ems = join(translations.entityMapping)
                        addEq(ems.entityTableName, "product_variation_map_entry_values")
                        addEq(ems.entityColumnName, "value")
                    }.rowCount(),
                ).isEqualTo(0)
                assertThat(createYawnCriteria(DbCatalogProductVariationMapEntryValue_DbLocalizedDataTable).rowCount()).isEqualTo(0)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `translate a description of over 5K bytes`() {
        val brand = brandBuilderProvider.get().build()
        val description = "This is a" + " really.. ".repeat(500) + "long description"
        val originalProduct = productBuilderProvider.get()
            .setDescription(description)
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token!!)
            val localizedData = dbProduct.getDataForLocale(LocaleKey(country = null, language = Language.FRA))
            with(localizedData!!.descriptionTranslation!!) {
                assertThat(text).startsWith(frPrefix)

                // The handlers split the text into chunks. Each chunk will have the fr prefix.
                assertThat(text.replace(frPrefix, "")).isEqualTo(description)
                assertThat(state).isEqualTo(Translation.State.TRANSLATED)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `on-demand locale is carved out of eager description translation, but not name`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales + LocaleKey.POLISH)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales + LocaleKey.POLISH)
        settingsMutator.writeSingleValue(LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES, setOf(LocaleKey.POLISH.toLocaleId()))

        val brand = brandBuilderProvider.get().build()
        val originalProduct = productBuilderProvider.get()
            .setDescription("Some description")
            .setShortDescription("Some short description")
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            fun translatedLocalesFor(columnName: String): Set<LocaleKey> {
                return session.createYawnCriteria(DbCatalogTranslationTable) { translations ->
                    val ems = join(translations.entityMapping)
                    addEq(ems.entityTableName, "products")
                    addEq(ems.entityColumnName, columnName)
                }.list().mapToSet { it.localeKey }
            }

            assertThat(translatedLocalesFor(DbCatalogProduct::name.name.toSnakeCase()))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.POLISH)
            assertThat(translatedLocalesFor(DbCatalogProduct::description.name.toSnakeCase()))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH)
            assertThat(translatedLocalesFor(DbCatalogProduct::shortDescription.name.toSnakeCase()))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `Danish is carved out of eager description translation only for products with the Danish GPT leg`() {
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales + LocaleKey.DANISH)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales + LocaleKey.DANISH)
        settingsMutator.writeSingleValue(LocalizationSetting.ON_DEMAND_DESCRIPTION_LOCALES, setOf())
        val brand = brandBuilderProvider.get().build()

        settingsMutator.writeSingleValue(
            LocalizationSetting.ON_DEMAND_DESCRIPTION_TWO_STEP_LOCALES,
            setOf(LocaleKey.DANISH.toLocaleId()),
        )
        val productInShare = productBuilderProvider.get()
            .setDescription("Some description")
            .setShortDescription("Some short description")
            .build(brand)

        settingsMutator.writeSingleValue(LocalizationSetting.ON_DEMAND_DESCRIPTION_TWO_STEP_LOCALES, setOf())
        val productOutsideShare = productBuilderProvider.get()
            .setDescription("Some description")
            .setShortDescription("Some short description")
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            fun translatedLocalesFor(productToken: Token<PRODUCT>, columnName: String): Set<LocaleKey> {
                return session.createYawnCriteria(DbCatalogTranslationTable) { translations ->
                    val ems = join(translations.entityMapping)
                    addEq(ems.entityTableName, "products")
                    addEq(ems.entityColumnName, columnName)
                }.list()
                    .filter { it.localizableEntityIdentifier.asFieldIdentifier() == productToken.id }
                    .mapToSet { it.localeKey }
            }

            val inShareToken = productInShare.token!!.toToken<PRODUCT>()
            val outsideShareToken = productOutsideShare.token!!.toToken<PRODUCT>()
            val description = DbCatalogProduct::description.name.toSnakeCase()
            val shortDescription = DbCatalogProduct::shortDescription.name.toSnakeCase()
            val name = DbCatalogProduct::name.name.toSnakeCase()

            assertThat(translatedLocalesFor(inShareToken, description))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH)
            assertThat(translatedLocalesFor(inShareToken, shortDescription))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH)
            assertThat(translatedLocalesFor(inShareToken, name))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.DANISH)

            assertThat(translatedLocalesFor(outsideShareToken, description))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.DANISH)
            assertThat(translatedLocalesFor(outsideShareToken, shortDescription))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.DANISH)
            assertThat(translatedLocalesFor(outsideShareToken, name))
                .containsExactlyInAnyOrder(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.DANISH)
        }
    }

    @Test
    @RunJobs
    fun `unpublished products are not localized`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        val brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get()
            .setShortDescription("short")
            .setDescription("description")
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Name here",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .addVariations("Size", "S", "M", "L")
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)

        val productTables = setOf(
            "products",
            "product_customizations",
        )

        val productTranslationsCount = transactor.callPrimaryReadOnly { session ->
            val dbProductTranslations = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogTranslationTable) { translations ->
                    val ems = join(translations.entityMapping)
                    addIn(ems.entityTableName, productTables)
                }.list()
            }

            assertThat(dbProductTranslations).allMatch { it.source == TranslationSource.USER }
            dbProductTranslations.size
        }

        brandUserTesterFactory.signUp(brand).updateProduct(
            product.copy(
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyType = serviceEventFixture.fakeTaxonomyType(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductTranslations = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogTranslationTable) { translations ->
                    val ems = join(translations.entityMapping)
                    addIn(ems.entityTableName, productTables)
                }.list()
            }

            // Now that the product is published, we've translated.
            assertThat(dbProductTranslations.size).isEqualTo(productTranslationsCount * locales.size)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `admin uses brand language while impersonating and updating products`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.BRAND_AVAILABLE_LOCALES_V2,
            value = setOf(FRENCH, GERMAN, ENGLISH),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.SUPPORTED_LOCALES,
            value = setOf(FRENCH, GERMAN, ENGLISH),
        )

        val adminUserTester = adminUserTesterFactory.create(localeKey = ENGLISH)
        val germanBrand = brandBuilderProvider.get()
            .setBasedIn(Country.DEU)
            .build()
        val germanBrandUser = brandUserTesterFactory.signUp(germanBrand, localeKey = GERMAN)

        // When brand edits product, it should treat original locale as german.
        val product = germanBrandUser.updateProduct(
            productBuilderProvider.get()
                .setName("german candle")
                .setLocaleKey(GERMAN)
                .build(germanBrand),
        ).product!!
        val productToken = product.token!!.toToken<PRODUCT>()

        // When admin edits the products without impersonation, it will use brand's lang as product locale
        adminUserTester.updateProduct(
            product.copyClearedCents().copy(name = "updated german candle"),
        )

        var productInEnglish = adminUserTester.getProduct(productToken)
        assertThat(productInEnglish.name).isEqualTo("en:updated german candle")

        // When admin edits the products with impersonation, it will use brand's lang as product locale
        adminUserTester.impersonate(germanBrand)
            .updateProduct(
                product.copyClearedCents().copy(
                    name = "updated german candle 2",
                ),
            )

        productInEnglish = adminUserTester.getProduct(productToken)
        assertThat(productInEnglish.name).isEqualTo("en:updated german candle 2")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `admin uses brand language while using editAsBrand token`() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.BRAND_AVAILABLE_LOCALES_V2,
            value = setOf(FRENCH, GERMAN, ENGLISH),
        )
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.SUPPORTED_LOCALES,
            value = setOf(FRENCH, GERMAN, ENGLISH),
        )

        val adminUserTester = adminUserTesterFactory.create(localeKey = ENGLISH)
        val germanBrand = brandBuilderProvider.get()
            .setBasedIn(Country.DEU)
            .build()
        val germanBrandUser = brandUserTesterFactory.signUp(germanBrand, localeKey = GERMAN)

        // When brand edits the products, it should treat original locale as german.
        val product = germanBrandUser.updateProduct(
            productBuilderProvider.get()
                .setLocaleKey(GERMAN)
                .setName("german candle")
                .build(germanBrand),
        ).product!!
        val productToken = product.token!!.toToken<PRODUCT>()

        assertThat(adminUserTester.getProduct(productToken).name).isEqualTo("en:german candle")

        // When admin edits the products with editAsBrandToken, it should use brand's lang as product locale
        adminUserTester.editingAsBrand(germanBrand) {
            adminUserTester.updateProduct(
                product.copyClearedCents().copy(name = "updated german candle 3"),
            )
        }

        assertThat(adminUserTester.getProduct(productToken).name).isEqualTo("en:updated german candle 3")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `maker editors edit the names and descriptions of non-English brands' products in the brand's language, not their own`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = LocaleKey.FRENCH)

        val product = productBuilderProvider.get().build(brand)
        brandUser.updateProduct(
            product.copy(
                name = "Bougie",
                description = "Elle est grande",
            ),
        )

        val makerEditor = makerEditorUserTesterFactory.create()
        makerEditor.updateProduct(
            product.copy(
                name = "Verre",
                description = "Elle est petite",
            ).toBrandProductUpdate(),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.name).isEqualTo("Verre")
            assertThat(dbProduct.description).isEqualTo("Elle est petite")
        }
    }

    @Test
    @RunJobs
    fun `when a product is localized, an event is published for each locale`() {
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get().build(brand)

        eventBus.clearAllEvents()

        // advance time so ParentEntityUpdater can update the updatedAt on the entities
        // TODO(FD-218975): remove this when we have a better way to run the ParentEntityUpdater in tests
        clock.advance(millis = 1000L)

        runPendingTranslationJobs()

        val productLocalizedEvents = eventBus.takeEvents<ProductLocalizedDataEvent>()
        val frenchEvent = productLocalizedEvents.singleOrNull { it.version == 1L && it.localeKey == LocaleKey.FRENCH }
        assertThat(frenchEvent)
            .withFailMessage("Couldn't find a French ProductLocalizedDataEvent with version 1 in $productLocalizedEvents")
            .isNotNull()
    }

    @Test
    @RunJobs
    fun `set short description to empty string should trigger localized data replication event`() {
        val brand = brandBuilderProvider.get().build()
        val brandUserTester = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().setShortDescription("this is a short description").build(brand)

        clock.advance(100)
        runAndClearPendingTranslationJobs()
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(shortDescription = ""),
        )
        clock.advance(100)
        eventBus.clearAllEvents()
        runAndClearPendingTranslationJobs()

        var localizedDataEventsByLocale = eventBus.takeEvents<ProductLocalizedDataEvent>().groupBy { it.localeKey }
        assertThat(localizedDataEventsByLocale).hasSize(2)
        assertThat(
            localizedDataEventsByLocale[LocaleKey.FRENCH]
                ?.single { it.shortDescriptionTranslation?.state == TRANSLATED }
                ?.shortDescriptionTranslation?.text,
        ).isEqualTo("fr:")

        // Advance clock to force the localized data to actually change. It's not cacheable so its version only bumped
        // when updated at is different.
        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(shortDescription = "abc"),
        )
        clock.advance(100)
        eventBus.clearAllEvents()
        runAndClearPendingTranslationJobs()

        localizedDataEventsByLocale = eventBus.takeEvents<ProductLocalizedDataEvent>().groupBy { it.localeKey }
        assertThat(localizedDataEventsByLocale).hasSize(2)
        assertThat(localizedDataEventsByLocale[LocaleKey.FRENCH]?.single()?.shortDescriptionTranslation?.text)
            .isEqualTo("fr:abc")
    }

    @Test
    @RunJobs
    fun `when a product is localized, the event is well formed`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        eventBus.clearAllEvents()

        // advance time so ParentEntityUpdater can update the updatedAt on the entities
        // TODO(FD-218975): remove this when we have a better way to run the ParentEntityUpdater in tests
        clock.advance(millis = 1000L)

        runPendingTranslationJobs()

        val productLocalizedEvents = eventBus.takeEvents<ProductLocalizedDataEvent>()
        val frenchEvent = productLocalizedEvents.single { it.version == 1L && it.localeKey == LocaleKey.FRENCH }
        with(frenchEvent) {
            assertThat(localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(parentToken).isEqualTo(product.token?.toToken<PRODUCT>())
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(nameTranslation.text).startsWith(frPrefix)
            assertThat(descriptionTranslation!!.text).startsWith(frPrefix)
            assertThat(shortDescriptionTranslation).isNull()
        }
    }

    private fun runPendingTranslationJobs() {
        val currentState = jobPublisher.willRunJobs()
        jobPublisher.runJobs(true, listOf(TRANSLATIONS))
        jobPublisher.processJobs()
        jobPublisher.runJobs(currentState)
    }

    private fun runAndClearPendingTranslationJobs() {
        val currentState = jobPublisher.willRunJobs()
        jobPublisher.runJobs(true, listOf(TRANSLATIONS))
        jobPublisher.processJobs()
        jobPublisher.runJobs(currentState)
        jobPublisher.clearAllJobs()
    }

    private fun cachedProduct(productToken: Token<PRODUCT>, localeKey: LocaleKey): Product? {
        return wireCache.getProductsByTokens(
            localeKey = localeKey,
            productTokens = listOf(productToken),
            useBestEffortLookup = true,
        )[productToken]
    }

    private fun seedFrenchDynamoTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = StoredTranslation(
                        text = "$dynamoPrefix$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.FRENCH,
                        state = TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }

    private fun getAndAssertTranslations(
        session: ReadSession,
        expectedProductToken: Token<PRODUCT>,
        expectedEntityColumnName: Set<String>,
    ): List<DbCatalogTranslation> {
        val dbProductTranslations = mutableListOf<DbCatalogTranslation>()

        for (columnName in expectedEntityColumnName) {
            val dbProductTranslationsByColumnName = session.createYawnCriteria(DbCatalogTranslationTable) { translations ->
                val ems = join(translations.entityMapping)
                addEq(ems.entityTableName, "products")
                addEq(ems.entityColumnName, columnName)
            }.list()

            assertThat(dbProductTranslationsByColumnName).hasSize(locales.size)
            assertThat(
                dbProductTranslationsByColumnName.map { dbTranslation ->
                    LocalizableEntityToken.tryParse(dbTranslation.localizableEntityIdentifier.asFieldIdentifier())!!.token
                },
            ).containsOnly(expectedProductToken)

            dbProductTranslations.addAll(dbProductTranslationsByColumnName)
        }

        return dbProductTranslations
    }
}
