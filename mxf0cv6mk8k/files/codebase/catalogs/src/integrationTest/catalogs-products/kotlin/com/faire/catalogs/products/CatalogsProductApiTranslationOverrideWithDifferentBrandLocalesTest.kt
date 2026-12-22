package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brand.updateBrand
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductAssert.Companion.assertProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.LocalizableStringId
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.localization.getIsoTwoLetter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductsTableDatabaseConstraints.DESCRIPTION_MAX_LENGTH
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.addTranslationOverride
import com.faire.product.replaceTranslationOverride
import com.faire.proto.data.Product
import com.faire.proto.data.Product.TranslatableField
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.Product.TranslatableField.SHORT_DESCRIPTION
import com.faire.proto.data.TranslationOverride
import com.faire.proto.product.BrandProductUpdate
import com.faire.test.RunJobs
import com.faire.translator.WriteTranslationForLocaleRequest.WriteTranslationForLocaleRequestItem
import com.faire.translator.client.FakeTranslatorClient
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.reflect.KProperty1
import com.faire.core.localization.persistence.Translation as StoredTranslation
import com.faire.localization.proto.LocaleKey as ProtoLocaleKey
import com.faire.translator.TranslationSource as ProtoTranslationSource

private const val ENGLISH_NAME = "English name"
private const val UPDATED_ENGLISH_NAME = "Updated English name"
private const val ENGLISH_DESCRIPTION = "English description"
private const val UPDATED_ENGLISH_DESCRIPTION = "Updated English description"
private const val ENGLISH_SHORT_DESCRIPTION = "English short description"
private const val UPDATED_FRENCH_NAME = "Nom mis à jour"
private const val UPDATED_FRENCH_DESCRIPTION = "Description mise à jour"
private const val GERMAN_NAME = "Deutscher Name"

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class CatalogsProductApiTranslationOverrideWithDifferentBrandLocalesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var translationRequestService: TranslationRequestService

    @Inject
    private lateinit var translationClient: TranslationClient

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    private val driftedBrandAndUser: Pair<BrandEvent, BrandUserTester> by lazy {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        for (localeKey in listOf(ENGLISH, FRENCH, GERMAN)) {
            serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, localeKey, active = true)
        }
        brand to brandUser
    }
    private val driftedBrand: BrandEvent get() = driftedBrandAndUser.first
    private val driftedBrandUser: BrandUserTester get() = driftedBrandAndUser.second

    @ParameterizedTest
    @MethodSource("parameters")
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `can override field without a source translation`(
        brandLocaleKey: LocaleKey,
        translationOverrideLocaleKey: LocaleKey,
    ) {
        val brand = brandBuilderProvider.get().build(catalogLocaleKey = brandLocaleKey)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = brandLocaleKey)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, translationOverrideLocaleKey, true)

        val product = productBuilderProvider.get()
            .setName("productWithFrenchOverride")
            .setDescription(null)
            .setShortDescription(null)
            .setLocaleKey(brandLocaleKey)
            .build(brand)

        // We expect this product update to create overrides.
        val productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )

        brandUser.updateProduct(productUpdate)
        val fetchedProduct = brandUser.getProduct(
            productToken = product.token!!,
            includeTranslationOverrides = true,
        )

        assertProduct(fetchedProduct)
            .hasProductDescriptionOverride(
                expectedDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )

        val retailer = retailerUserTesterFactory.signUp(localeKey = translationOverrideLocaleKey)
        val retailerProduct = retailer.getProductResponseByToken(productToken = product.token!!).product!!
        with(retailerProduct) {
            assertThat(name).isEqualTo("${translationOverrideLocaleKey.language.getIsoTwoLetter()}:productWithFrenchOverride")
            assertThat(description).isEqualTo("override")
        }
    }

    @ParameterizedTest
    @MethodSource("parameters")
    @RunJobs
    fun `create request with translation overrides applies the overrides and overrides are visible on response`(
        brandLocaleKey: LocaleKey,
        translationOverrideLocaleKey: LocaleKey,
    ) {
        val brand = brandBuilderProvider.get().build(catalogLocaleKey = brandLocaleKey)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = brandLocaleKey)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, translationOverrideLocaleKey, true)

        val product = productBuilderProvider.get()
            .setName("productWithFrenchOverride")
            .setDescription("placeholder")
            .setShortDescription("plchlder")
            .setLocaleKey(brandLocaleKey)
            .build(brand)
        val createdProduct = brandUser.createProduct(
            product.copy(
                name = "Something else",
                token = null,
                translationOverrides = listOf(
                    TranslationOverride(
                        fieldName = Product.TranslatableField.NAME.name,
                        fieldValue = "override",
                        locale = translationOverrideLocaleKey.toProto(),
                    ),
                    TranslationOverride(
                        fieldName = Product.TranslatableField.DESCRIPTION.name,
                        fieldValue = "override",
                        locale = translationOverrideLocaleKey.toProto(),
                    ),
                    TranslationOverride(
                        fieldName = Product.TranslatableField.SHORT_DESCRIPTION.name,
                        fieldValue = "override",
                        locale = translationOverrideLocaleKey.toProto(),
                    ),
                ),
            ),
        ).product!!

        assertThat(createdProduct.translationOverrides).hasSize(3)
        assertProduct(createdProduct)
            .hasProductNameOverride(
                expectedName = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductDescriptionOverride(
                expectedDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
    }

    @ParameterizedTest
    @MethodSource("parameters")
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `update requests with translation overrides apply the override and can be deleted`(
        brandLocaleKey: LocaleKey,
        translationOverrideLocaleKey: LocaleKey,
    ) {
        val brand = brandBuilderProvider.get().build(catalogLocaleKey = brandLocaleKey)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = brandLocaleKey)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, translationOverrideLocaleKey, true)

        val retailer = retailerUserTesterFactory.signUp(localeKey = translationOverrideLocaleKey)

        val product = productBuilderProvider.get()
            .setName("productWithFrenchOverride")
            .setDescription("placeholder")
            .setShortDescription("plchlder")
            .setLocaleKey(brandLocaleKey)
            .build(brand)

        // We expect this product update to create overrides.
        var productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
        var updatedProduct = brandUser.updateProduct(productUpdate).product!!

        assertThat(updatedProduct.translationOverrides).hasSize(3)
        assertProduct(updatedProduct)
            .hasProductNameOverride(
                expectedName = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductDescriptionOverride(
                expectedDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override",
                expectedLocale = translationOverrideLocaleKey,
            )

        var retailerProduct = retailer.getProductResponseByToken(productToken = product.token!!).product!!
        with(retailerProduct) {
            assertThat(name).isEqualTo("override")
            assertThat(description).isEqualTo("override")
        }

        // We expect this product update to update the existing overrides.
        productUpdate = productUpdate
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = "override 2",
                localeKey = translationOverrideLocaleKey,
            )
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = "override 2",
                localeKey = translationOverrideLocaleKey,
            )
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = "override 2",
                localeKey = translationOverrideLocaleKey,
            )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!

        assertThat(updatedProduct.translationOverrides).hasSize(3)
        assertProduct(updatedProduct)
            .hasProductNameOverride(
                expectedName = "override 2",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductDescriptionOverride(
                expectedDescription = "override 2",
                expectedLocale = translationOverrideLocaleKey,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override 2",
                expectedLocale = translationOverrideLocaleKey,
            )

        retailerProduct = retailer.getProductResponseByToken(productToken = product.token!!).product!!
        with(retailerProduct) {
            assertThat(name).isEqualTo("override 2")
            assertThat(description).isEqualTo("override 2")
        }

        // We expect this product update to delete the existing overrides.
        productUpdate = productUpdate
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = null,
                localeKey = translationOverrideLocaleKey,
            )
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = null,
                localeKey = translationOverrideLocaleKey,
            )
            .replaceTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = null,
                localeKey = translationOverrideLocaleKey,
            )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!
        assertThat(updatedProduct.translationOverrides).isEmpty()

        retailerProduct = retailer.getProductResponseByToken(productToken = product.token!!).product!!
        with(retailerProduct) {
            val translationPrefix = translationOverrideLocaleKey.language.getIsoTwoLetter()
            assertThat(name).isEqualTo("$translationPrefix:productWithFrenchOverride")
            assertThat(description).isEqualTo("$translationPrefix:placeholder")
        }
    }

    @ParameterizedTest
    @MethodSource("parameters")
    @RunJobs
    fun `translation override updates are idempotent`(
        brandLocaleKey: LocaleKey,
        translationOverrideLocaleKey: LocaleKey,
    ) {
        val brand = brandBuilderProvider.get().build(catalogLocaleKey = brandLocaleKey)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey = brandLocaleKey)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, translationOverrideLocaleKey, true)

        val retailer = retailerUserTesterFactory.signUp(localeKey = translationOverrideLocaleKey)

        val product = productBuilderProvider.get()
            .setName("productWithFrenchOverride")
            .setDescription("placeholder")
            .setShortDescription("plchlder")
            .setLocaleKey(brandLocaleKey)
            .build(brand)

        val productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = translationOverrideLocaleKey,
            )

        repeat(2) {
            val updatedProduct = brandUser.updateProduct(productUpdate).product!!

            assertThat(updatedProduct.translationOverrides).hasSize(3)
            assertProduct(updatedProduct)
                .hasProductNameOverride(
                    expectedName = "override",
                    expectedLocale = translationOverrideLocaleKey,
                )
                .hasProductDescriptionOverride(
                    expectedDescription = "override",
                    expectedLocale = translationOverrideLocaleKey,
                )
                .hasProductShortDescriptionOverride(
                    expectedShortDescription = "override",
                    expectedLocale = translationOverrideLocaleKey,
                )

            val retailerProduct = retailer.getProductResponseByToken(productToken = product.token!!).product!!
            with(retailerProduct) {
                assertThat(name).isEqualTo("override")
                assertThat(description).isEqualTo("override")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `machine translate keeps the english override on a french product and serves it as the english name`() {
        val brand = brandBuilderProvider.get().build(LocaleKey.FRENCH)
        val brandUserTester = brandUserTesterFactory.signUp(brand, localeKey = LocaleKey.FRENCH)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.ENGLISH, true)

        val product = productBuilderProvider.get()
            .setName("savon amour")
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)

        val productUpdate = product
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = "amour soap",
                localeKey = LocaleKey.ENGLISH,
            )

        brandUserTester.updateProduct(productUpdate)

        val fetchedProduct = brandUserTester.getProduct(
            productToken = product.token!!,
            includeTranslationOverrides = true,
        )

        assertThat(fetchedProduct.translationOverrides).hasSize(1)

        val requests = transactor.callPrimaryReadOnly { session ->

            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            val enLocalizedData = dbProduct.getDataForLocale(LocaleKey.ENGLISH)
            val deLocalizedData = dbProduct.getDataForLocale(LocaleKey.GERMAN)

            val enRequest = translationRequestService.convertDbTranslationToTranslationRequest(
                session = session,
                dbTranslation = enLocalizedData!!.nameTranslation,
                translationSourceToUse = TranslationSource.AMAZON,
            )!!
            val deRequest = translationRequestService.convertDbTranslationToTranslationRequest(
                session = session,
                dbTranslation = deLocalizedData!!.nameTranslation,
                translationSourceToUse = TranslationSource.AMAZON,
            )!!

            listOf(enRequest, deRequest)
        }

        translationClient.enqueueMachineTranslationRequests(
            translationRequests = requests,
            shouldUseLocalTranslations = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val engLocalizedData = dbProduct.getDataForLocale(LocaleKey.ENGLISH)
            val deLocalizedData = dbProduct.getDataForLocale(LocaleKey.GERMAN)

            assertThat(engLocalizedData?.nameTranslation?.text).isEqualTo("amour soap")
            assertThat(deLocalizedData?.nameTranslation?.text).isEqualTo("de:savon amour")
            assertThat(dbProduct.machineTranslatedEnglishName).isEqualTo("amour soap")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `an override on the source locale of a drifted product is saved as the source and re-translated`() {
        val product = createEnglishProductThenSwitchBrandToFrench()
        driftedBrandUser.updateProduct(overridesUpdate(product, listOf(NAME to GERMAN_NAME), localeKey = GERMAN))
        translatorClient.clear()

        driftedBrandUser.updateProduct(overridesUpdate(refetch(product), listOf(NAME to UPDATED_ENGLISH_NAME)))

        assertThat(baseName(product)).isEqualTo(UPDATED_ENGLISH_NAME)
        assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo(UPDATED_ENGLISH_NAME to TranslationSource.USER)
        assertThat(translationOf(product, NAME, GERMAN)).isEqualTo(GERMAN_NAME to TranslationSource.OVERRIDE)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).containsExactly(ENGLISH.toProto())
        assertThat(allWriteRequestItems.filter { it.source == ProtoTranslationSource.USER })
            .noneMatch { it.locale == FRENCH.toProto() }
        assertThat(fanOutTargetsOf(UPDATED_ENGLISH_NAME)).contains(FRENCH.toProto())
        assertThat(translatorClient.removeOverrideProtoRequests).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, product.token!!).machineTranslatedEnglishName)
                .isEqualTo(UPDATED_ENGLISH_NAME)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `overrides are routed per field by where each field's source lives`() {
        val product = createEnglishProductThenSwitchBrandToFrench()
        driftedBrandUser.updateProduct(
            baseUpdate(product, BrandProductUpdate::description) { it.copy(description = UPDATED_FRENCH_DESCRIPTION) },
        )
        translatorClient.clear()

        driftedBrandUser.updateProduct(
            overridesUpdate(
                refetch(product),
                listOf(NAME to UPDATED_ENGLISH_NAME, DESCRIPTION to UPDATED_ENGLISH_DESCRIPTION),
            ),
        )

        assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo(UPDATED_ENGLISH_NAME to TranslationSource.USER)
        assertThat(translationOf(product, DESCRIPTION, ENGLISH))
            .isEqualTo(UPDATED_ENGLISH_DESCRIPTION to TranslationSource.OVERRIDE)
        assertThat(translationOf(product, DESCRIPTION, FRENCH))
            .isEqualTo(UPDATED_FRENCH_DESCRIPTION to TranslationSource.USER)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).containsExactly(ENGLISH.toProto())
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_DESCRIPTION)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `an override that matches the source up to whitespace changes nothing`() {
        val product = createEnglishProductThenSwitchBrandToFrench()

        driftedBrandUser.updateProduct(overridesUpdate(product, listOf(NAME to ENGLISH_NAME)))
        driftedBrandUser.updateProduct(overridesUpdate(refetch(product), listOf(NAME to "  $ENGLISH_NAME ")))

        assertThat(baseName(product)).isEqualTo(ENGLISH_NAME)
        assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo(ENGLISH_NAME to TranslationSource.USER)
        assertThat(allWriteRequestItems).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a blank override on the source locale leaves the source alone`() {
        val product = createEnglishProductThenSwitchBrandToFrench()

        driftedBrandUser.updateProduct(overridesUpdate(product, listOf(DESCRIPTION to " ")))

        assertThat(translationOf(product, DESCRIPTION, ENGLISH)).isEqualTo(ENGLISH_DESCRIPTION to TranslationSource.USER)
        assertThat(sourceWriteLocalesOf(" ")).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `an override is recognised as on the source locale from Dynamo when CRDB does not say so`() {
        val product = createEnglishProductThenSwitchBrandToFrench()
        markCrdbNameNotUser(product, ENGLISH)
        seedDynamoUserSource(product, ENGLISH)

        driftedBrandUser.updateProduct(overridesUpdate(refetch(product), listOf(NAME to UPDATED_ENGLISH_NAME)))

        assertThat(baseName(product)).isEqualTo(UPDATED_ENGLISH_NAME)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).containsExactly(ENGLISH.toProto())
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `duplicate Dynamo USER rows are not trusted to identify the source locale`() {
        val product = createEnglishProductThenSwitchBrandToFrench()
        markCrdbNameNotUser(product, ENGLISH)
        seedDynamoUserSource(product, ENGLISH)
        seedDynamoUserSource(product, FRENCH, bypassOverwriteMatrix = true)

        driftedBrandUser.updateProduct(overridesUpdate(refetch(product), listOf(NAME to UPDATED_ENGLISH_NAME)))

        assertThat(baseName(product)).isEqualTo(ENGLISH_NAME)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a stale USER row that no longer matches the source does not overwrite the source`() {
        val product = createEnglishProductThenSwitchBrandToFrench()
        driftedBrandUser.updateProduct(baseUpdate(product, BrandProductUpdate::name) { it.copy(name = UPDATED_FRENCH_NAME) })
        translatorClient.clear()

        driftedBrandUser.updateProduct(overridesUpdate(refetch(product), listOf(NAME to UPDATED_ENGLISH_NAME)))

        assertThat(baseName(product)).isEqualTo(UPDATED_FRENCH_NAME)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a base sent with a source locale override moves the source to the default and keeps the override`() {
        val product = createEnglishProductThenSwitchBrandToFrench()

        driftedBrandUser.updateProduct(
            overridesUpdate(product, listOf(NAME to UPDATED_ENGLISH_NAME)).copy(
                name = ENGLISH_NAME,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::translationOverrides)
                    .build(),
            ),
        )

        assertThat(baseName(product)).isEqualTo(ENGLISH_NAME)
        assertThat(translationOf(product, NAME, FRENCH)).isEqualTo(ENGLISH_NAME to TranslationSource.USER)
        assertThat(translationOf(product, NAME, ENGLISH))
            .isEqualTo(UPDATED_ENGLISH_NAME to TranslationSource.OVERRIDE)
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `a base and an override for the same locale in one update keep the base`() {
        val product = createEnglishProduct(listOf())

        driftedBrandUser.updateProduct(
            overridesUpdate(product, listOf(NAME to UPDATED_ENGLISH_NAME)).copy(
                name = "Base wins",
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::translationOverrides)
                    .build(),
            ),
        )

        assertThat(baseName(product)).isEqualTo("Base wins")
        assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo("Base wins" to TranslationSource.USER)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `creating a product with an override on its own locale keeps the base whether or not they match`() {
        val identical = createEnglishProduct(listOf(NAME to ENGLISH_NAME))
        val differing = createEnglishProduct(listOf(NAME to UPDATED_ENGLISH_NAME))

        assertThat(listOf(identical, differing)).allSatisfy { product ->
            assertThat(baseName(product)).isEqualTo(ENGLISH_NAME)
            assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo(ENGLISH_NAME to TranslationSource.USER)
        }
        assertThat(sourceWriteLocalesOf(UPDATED_ENGLISH_NAME)).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `source edits over the field length limits are rejected`() {
        val product = createEnglishProductThenSwitchBrandToFrench()

        for ((field, maxLength, expectedMessage) in listOf(
            Triple(NAME, NAME_MAX_LENGTH, "Name must be at most $NAME_MAX_LENGTH characters"),
            Triple(DESCRIPTION, DESCRIPTION_MAX_LENGTH, "Description must be at most $DESCRIPTION_MAX_LENGTH characters"),
            Triple(
                SHORT_DESCRIPTION,
                MAX_SHORT_DESCRIPTION_LENGTH,
                "Short description must be at most $MAX_SHORT_DESCRIPTION_LENGTH characters",
            ),
        )) {
            assertThatThrownBy {
                driftedBrandUser.updateProduct(overridesUpdate(product, listOf(field to "a".repeat(maxLength + 1))))
            }
                .isBadRequest(expectedMessage)
        }
        assertThat(baseName(product)).isEqualTo(ENGLISH_NAME)
        assertThat(translationOf(product, NAME, ENGLISH)).isEqualTo(ENGLISH_NAME to TranslationSource.USER)
        assertThat(translationOf(product, DESCRIPTION, ENGLISH)).isEqualTo(ENGLISH_DESCRIPTION to TranslationSource.USER)
        assertThat(translationOf(product, SHORT_DESCRIPTION, ENGLISH))
            .isEqualTo(ENGLISH_SHORT_DESCRIPTION to TranslationSource.USER)
    }

    private fun createEnglishProduct(overrides: List<Pair<TranslatableField, String>>): Product {
        return productBuilderProvider.get()
            .setName(ENGLISH_NAME)
            .setDescription(ENGLISH_DESCRIPTION)
            .setShortDescription(ENGLISH_SHORT_DESCRIPTION)
            .setLocaleKey(ENGLISH)
            .setTranslationOverrides(
                overrides.map { (field, value) ->
                    TranslationOverride(fieldName = field.name, fieldValue = value, locale = ENGLISH.toProto())
                },
            )
            .build(driftedBrand)
    }

    private fun createEnglishProductThenSwitchBrandToFrench(): Product {
        val product = createEnglishProduct(listOf())
        driftedBrandUser.setLocale(FRENCH)
        serviceEventFixture.updateBrand(driftedBrand.token) { it.copy(catalogBuildLocaleKey = FRENCH) }
        translatorClient.clear()
        return refetch(product)
    }

    private fun refetch(product: Product): Product {
        return driftedBrandUser.getProduct(product.token!!, includeTranslationOverrides = true)
    }

    private fun overridesUpdate(
        product: Product,
        overrides: List<Pair<TranslatableField, String>>,
        localeKey: LocaleKey = ENGLISH,
    ): BrandProductUpdate {
        return overrides
            .fold(product) { updated, (field, value) ->
                updated.addTranslationOverride(fieldName = field, fieldValue = value, localeKey = localeKey)
            }
            .toBrandProductUpdate()
            .copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::translationOverrides)
                    .build(),
            )
    }

    private fun baseUpdate(
        product: Product,
        field: KProperty1<BrandProductUpdate, *>,
        update: (BrandProductUpdate) -> BrandProductUpdate,
    ): BrandProductUpdate {
        return update(product.toBrandProductUpdate())
            .copy(updateMask = FieldMaskBuilder<BrandProductUpdate>().add(field).build())
    }

    private fun baseName(product: Product): String {
        return transactor.callPrimaryReadOnly { session -> findDbProduct(session, product).name }
    }

    private fun translationOf(
        product: Product,
        field: TranslatableField,
        localeKey: LocaleKey,
    ): Pair<String?, TranslationSource?> = transactor.callPrimaryReadOnly { session ->
        val data = findDbProduct(session, product).getDataForLocale(localeKey)
        val translation = when (field) {
            NAME -> data?.nameTranslation
            DESCRIPTION -> data?.descriptionTranslation
            SHORT_DESCRIPTION -> data?.shortDescriptionTranslation
            TranslatableField.TRANSLATABLE_FIELD_UNKNOWN -> null
        }
        translation?.text to translation?.source
    }

    private fun stringIdOf(product: Product, sourceProperty: KProperty1<DbCatalogProduct, *>): LocalizableStringId {
        return transactor.callPrimaryReadOnly { session ->
            extractor.getStringId(findDbProduct(session, product), sourceProperty)!!
        }
    }

    private fun markCrdbNameNotUser(product: Product, localeKey: LocaleKey) {
        transactor.callPrimary { session ->
            findDbProduct(session, product)
                .getDataForLocale(localeKey)!!
                .nameTranslation
                .source = TranslationSource.FAKE
        }
    }

    private fun seedDynamoUserSource(product: Product, localeKey: LocaleKey, bypassOverwriteMatrix: Boolean = false) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = stringIdOf(product, DbCatalogProduct::name),
            sourceText = ENGLISH_NAME,
            sourceLocale = localeKey,
            translation = StoredTranslation(
                text = ENGLISH_NAME,
                source = TranslationSource.USER,
                locale = localeKey,
                state = TRANSLATED,
            ),
            bypassOverwriteMatrix = bypassOverwriteMatrix,
        )
    }

    private fun findDbProduct(session: ReadSession, product: Product): DbCatalogProduct {
        return ProductQueries.findByTokenOrNull(session, product.token!!.toToken<PRODUCT>())!!
    }

    private val allWriteRequestItems: List<WriteTranslationForLocaleRequestItem>
        get() = translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }

    private fun sourceWriteLocalesOf(text: String): List<ProtoLocaleKey?> {
        return allWriteRequestItems
            .filter { it.text == text && it.source == ProtoTranslationSource.USER }
            .map { it.locale }
    }

    private fun fanOutTargetsOf(sourceText: String): List<ProtoLocaleKey> {
        val stringId = allWriteRequestItems
            .single { it.text == sourceText && it.source == ProtoTranslationSource.USER }
            .localizableStringId
        return translatorClient.enqueueTranslationsForLocalesProtoRequests
            .asSequence()
            .flatMap { it.requestItems }
            .filter { it.localizableStringId == stringId }
            .flatMap { it.targetLocaleKeys }
            .toList()
    }

    companion object {
        @JvmStatic
        fun parameters(): List<Array<Any?>> {
            return listOf(
                arrayOf(LocaleKey.ENGLISH, LocaleKey.FRENCH),
                arrayOf(LocaleKey.FRENCH, LocaleKey.ENGLISH),
            )
        }
    }
}
