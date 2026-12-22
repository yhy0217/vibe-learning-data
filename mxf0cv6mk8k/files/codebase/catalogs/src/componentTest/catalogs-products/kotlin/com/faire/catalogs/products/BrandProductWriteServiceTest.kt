package com.faire.catalogs.products

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.entities.DbCatalogProductOption.Companion.getProductOptionsByTokensIfPresent
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.jobs.IncrementManualProductCreationMilestoneJob
import com.faire.catalogs.products.service.BrandProductWriteService
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.TestLocalizationLookaheadDynamoModule
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.seedMap
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.addTranslationOverride
import com.faire.product.updateSingleOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.TranslationOverride
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION
import com.faire.settings.SettingsMutator
import com.faire.users.FakeInternalMilestoneServiceApi
import com.faire.users.internal_service.GetUserMilestoneRequest
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DYNAMO_PREFIX = "dynamo:"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandProductWriteServiceTest {
    @MiskTestModule
    private val module = Modules.override(CatalogsBuildersComponentTestModule)
        .with(TestLocalizationLookaheadDynamoModule, FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandProductWriteService: BrandProductWriteService

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var internalMilestoneServiceApi: FakeInternalMilestoneServiceApi

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var staleDynamoProductFixture: StaleDynamoProductFixture

    private lateinit var brand: BrandEvent
    private lateinit var userToken: Token<USER>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.ENGLISH)
        userToken = requireNotNull(sessionDataProvider.setBrandUser(brandToken = brand.token).userToken)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.FRENCH, true)
    }

    @Test
    fun `create returns product with translation overrides and warms the raw product wire cache`() {
        val productTemplate = productBuilderProvider.get()
            .setName("Template product")
            .setDescription("Template description")
            .setShortDescription("Template short description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
        val productCreate = productTemplate
            .withoutLegacySaleStateFields()
            .copy(
                token = null,
                name = "Created product",
                description = "Created description",
                shortDescription = "Created short description",
                translationOverrides = frenchTranslationOverrides(
                    name = "Produit créé",
                    description = "Description créée",
                    shortDescription = "Description courte créée",
                ),
            )
            .updateSingleOption { copy(token = null) }
            .toBrandProductUpdate()

        val createdProduct = actionScopedRequestInformationProvider.enteringActionScope {
            val createdProduct = brandProductWriteService.createProduct(productCreate)
            assertProductWireCacheContainsPostWriteProduct(
                product = createdProduct,
                expectedName = "Created product",
            )
            createdProduct
        }

        assertThat(createdProduct.translationOverrides).containsExactlyInAnyOrderElementsOf(
            frenchTranslationOverrides(
                name = "Produit créé",
                description = "Description créée",
                shortDescription = "Description courte créée",
            ),
        )
    }

    @Test
    fun `create populates the change source context with the current user as creator`() {
        val productCreate = buildManualProductCreate("Product for change source context")

        productChangeSourceContext.reset()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = userToken,
                createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            ),
            null, // cleaned after creation
        )
    }

    @Test
    fun `create warms only the raw product and option wire caches for dynamo localized products`() {
        val productCreate = buildManualProductCreate("Dynamo localized product")

        val createdProduct = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }

        val productToken = createdProduct.token!!.toToken<PRODUCT>()
        val optionTokens = createdProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        assertProductWireCacheContainsPostWriteProduct(
            product = createdProduct,
            expectedName = "Dynamo localized product",
        )
        assertThat(cachedProduct(productToken, LocaleKey.ENGLISH)).isNull()
        assertThat(
            wireCache.getProductOptionsByTokensIfPresent(
                localeKey = LocaleKey.RAW,
                productOptionTokens = optionTokens,
            ).keys,
        ).containsExactlyInAnyOrderElementsOf(optionTokens)
        assertThat(
            wireCache.getProductOptionsByTokensIfPresent(
                localeKey = LocaleKey.ENGLISH,
                productOptionTokens = optionTokens,
            ),
        ).isEmpty()
    }

    @Test
    fun `update warms only the raw product wire cache for dynamo localized products`() {
        val product = productBuilderProvider.get()
            .setName("Original dynamo localized product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
        val productUpdate = product
            .withoutLegacySaleStateFields()
            .copy(name = "Updated dynamo localized product")
            .toBrandProductUpdate()

        val updatedProduct = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.updateProduct(productUpdate)
        }

        assertProductWireCacheContainsPostWriteProduct(
            product = updatedProduct,
            expectedName = "Updated dynamo localized product",
        )
        assertThat(cachedProduct(updatedProduct.token!!.toToken(), LocaleKey.ENGLISH)).isNull()
    }

    @Test
    fun `update returns the edited product over a stale dynamo row`() {
        enableLookaheadLocalization()
        val productUpdate = staleDynamoProductFixture.editedUpdate(staleDynamoProductFixture.create(brand))

        val updatedProduct = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.updateProduct(productUpdate)
        }

        staleDynamoProductFixture.assertEditedText(updatedProduct)
    }

    @Test
    fun `update returns the first pass product when the key index is disabled`() {
        enableLookaheadLocalization()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)
        val productUpdate = staleDynamoProductFixture.editedUpdate(staleDynamoProductFixture.create(brand))

        val updatedProduct = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.updateProduct(productUpdate)
        }

        staleDynamoProductFixture.assertOriginalText(updatedProduct)
    }

    @Test
    fun `read after create is served from the raw product wire cache and localized from dynamo`() {
        val productCreate = buildManualProductCreate("Dynamo localized product")
        val createdProduct = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }
        val productToken = createdProduct.token!!.toToken<PRODUCT>()
        seedGermanTranslations(productToken)

        val committedVersion = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).version
        }
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.version).isEqualTo(committedVersion)

        val readProduct = actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = LocaleKey.GERMAN.seedMap(),
        ) {
            brandProductWriteService.getProduct(productToken.id)
        }

        assertThat(readProduct.name).isEqualTo("${DYNAMO_PREFIX}Dynamo localized product")
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.name).isEqualTo("Dynamo localized product")
        assertThat(cachedProduct(productToken, LocaleKey.GERMAN)).isNull()
    }

    @Test
    fun `create publishes a milestone job whose handler increments the manual product creation milestone`() {
        assertThat(currentUserMilestoneCount(userToken)).isNull()

        val productCreate = buildManualProductCreate("First manual product")
        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }

        assertThat(jobPublisher.publishedJobs<IncrementManualProductCreationMilestoneJob>()).containsExactly(
            IncrementManualProductCreationMilestoneJob(brandToken = brand.token, userToken = userToken),
        )

        jobPublisher.processJobsOfType<IncrementManualProductCreationMilestoneJob>()
        assertThat(currentUserMilestoneCount(userToken)).isEqualTo(1)
    }

    @Test
    fun `create publishes the manual product creation milestone job scoped to the creating user`() {
        val firstUserProductCreate = buildManualProductCreate("First user product")
        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(firstUserProductCreate)
        }
        assertThat(jobPublisher.takePublishedJobs<IncrementManualProductCreationMilestoneJob>()).containsExactly(
            IncrementManualProductCreationMilestoneJob(brandToken = brand.token, userToken = userToken),
        )

        val secondUserToken = requireNotNull(sessionDataProvider.setBrandUser(brandToken = brand.token).userToken)
        val secondUserProductCreate = buildManualProductCreate("Second user product")
        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(secondUserProductCreate)
        }
        assertThat(jobPublisher.takePublishedJobs<IncrementManualProductCreationMilestoneJob>()).containsExactly(
            IncrementManualProductCreationMilestoneJob(brandToken = brand.token, userToken = secondUserToken),
        )
    }

    @Test
    fun `create does not publish a milestone job when idempotence token matches existing product`() {
        val productCreate = productBuilderProvider.get()
            .setName("Idempotent manual product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
            .withoutLegacySaleStateFields()
            .copy(token = null, idempotenceToken = "manual-product-idempotence-token")
            .updateSingleOption { copy(token = null) }
            .toBrandProductUpdate()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }
        assertThat(jobPublisher.takePublishedJobs<IncrementManualProductCreationMilestoneJob>()).hasSize(1)

        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.createProduct(productCreate)
        }
        assertThat(jobPublisher.publishedJobs<IncrementManualProductCreationMilestoneJob>()).isEmpty()
    }

    private fun enableLookaheadLocalization() {
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        settingsMutator.writeSingleValue(ENABLE_LOOKAHEAD_LOCALIZATION, true)
    }

    private fun buildManualProductCreate(name: String): BrandProductUpdate = productBuilderProvider.get()
        .setName(name)
        .setLocaleKey(LocaleKey.ENGLISH)
        .build(brand)
        .withoutLegacySaleStateFields()
        .copy(token = null)
        .updateSingleOption { copy(token = null) }
        .toBrandProductUpdate()

    private fun currentUserMilestoneCount(userToken: Token<USER>): Long? =
        internalMilestoneServiceApi.getMilestone(
            GetUserMilestoneRequest(
                userToken = userToken.id,
                userMilestone = UserMilestone(
                    brandMilestone = BrandMilestone.MANUAL_PRODUCT_CREATED_VIA_SPE,
                ),
                brandToken = brand.token.id,
            ),
        ).execute().body()?.userMilestone?.count

    @Test
    fun `update returns product with translation overrides and refreshes the raw product wire cache`() {
        val product = productBuilderProvider.get()
            .setName("Original product")
            .setDescription("Original description")
            .setShortDescription("Original short description")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
        val productUpdate = product
            .withoutLegacySaleStateFields()
            .copy(
                name = "Updated product",
                description = "Updated description",
                shortDescription = "Updated short description",
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.NAME,
                fieldValue = "Produit modifié",
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION,
                fieldValue = "Description modifiée",
                localeKey = LocaleKey.FRENCH,
            )
            .addTranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION,
                fieldValue = "Description courte modifiée",
                localeKey = LocaleKey.FRENCH,
            )
            .toBrandProductUpdate()

        val updatedProduct = actionScopedRequestInformationProvider.enteringActionScope {
            val updatedProduct = brandProductWriteService.updateProduct(productUpdate)
            assertProductWireCacheContainsPostWriteProduct(
                product = updatedProduct,
                expectedName = "Updated product",
            )
            updatedProduct
        }

        assertThat(updatedProduct.translationOverrides).containsExactlyInAnyOrderElementsOf(
            frenchTranslationOverrides(
                name = "Produit modifié",
                description = "Description modifiée",
                shortDescription = "Description courte modifiée",
            ),
        )
    }

    @Test
    fun `update populates the change source context with the current user as creator`() {
        val product = productBuilderProvider.get().setLocaleKey(LocaleKey.ENGLISH).build(brand)
        val productUpdate = product.withoutLegacySaleStateFields().toBrandProductUpdate()

        productChangeSourceContext.reset()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.updateProduct(productUpdate)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = userToken,
                createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            ),
            null, // cleaned after update
        )
    }

    @Test
    fun `delete populates the change source context with the current user as creator`() {
        val product = productBuilderProvider.get().setLocaleKey(LocaleKey.ENGLISH).build(brand)

        productChangeSourceContext.reset()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandProductWriteService.deleteProduct(product.token!!.toToken<PRODUCT>())
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource(
                createdBy = Product.CreatedBy.BRAND,
                createdByUserToken = userToken,
                createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            ),
            null, // cleaned after deletion
        )
    }

    private fun frenchTranslationOverrides(
        name: String,
        description: String,
        shortDescription: String,
    ): List<TranslationOverride> {
        return listOf(
            TranslationOverride(
                fieldName = Product.TranslatableField.NAME.name,
                fieldValue = name,
                locale = LocaleKey.FRENCH.toProto(),
            ),
            TranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION.name,
                fieldValue = description,
                locale = LocaleKey.FRENCH.toProto(),
            ),
            TranslationOverride(
                fieldName = Product.TranslatableField.SHORT_DESCRIPTION.name,
                fieldValue = shortDescription,
                locale = LocaleKey.FRENCH.toProto(),
            ),
        )
    }

    private fun seedGermanTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.FRENCH,
                    translation = Translation(
                        text = "$DYNAMO_PREFIX$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.GERMAN,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }

    private fun cachedProduct(productToken: Token<PRODUCT>, localeKey: LocaleKey): Product? {
        return wireCache.getProductsByTokens(
            localeKey = localeKey,
            productTokens = listOf(productToken),
            useBestEffortLookup = true,
        )[productToken]
    }

    private fun assertProductWireCacheContainsPostWriteProduct(
        product: Product,
        expectedName: String,
    ) {
        val cachedProduct = requireNotNull(cachedProduct(product.token!!.toToken(), LocaleKey.RAW))

        with(cachedProduct) {
            assertThat(token).isEqualTo(product.token)
            assertThat(name).isEqualTo(expectedName)
            assertThat(version).isEqualTo(product.version)
            assertThat(options.map { it.token }).containsExactlyElementsOf(product.options.map { it.token })
            assertThat(translationOverrides).isEmpty()
        }
    }
}
