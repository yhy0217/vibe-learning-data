package com.faire.catalogs.products.service

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DataUpdateStrategy
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.api.common.toValidatedToken
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator
import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.InventorySignalSyncOrchestrator
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.localization.service.ProductTranslationOverrideManager
import com.faire.catalogs.persistence.entities.DbCatalogPhysicalMeasurements
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductFactory
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.hasActiveCustomizations
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.prepack.service.PrepackProductCollectionValidator
import com.faire.catalogs.prepack.service.ProductPrepackValidationUpdateClassifier
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.ProductCreationEvent
import com.faire.catalogs.products.ProductOptionCreationEvent
import com.faire.catalogs.products.ProductUpdateSourceEvent
import com.faire.catalogs.products.api.CatalogProductImageSelector
import com.faire.catalogs.products.customization.service.ProductCustomizationService
import com.faire.catalogs.products.fulfillment.service.NewProductOptionFulfillmentStrategyInitializer
import com.faire.catalogs.products.jobs.UpdateProductVariationAttributeValuesJob
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeWriter
import com.faire.catalogs.products.metrics.ProductManagerPhaseExecutionTimeMetric
import com.faire.catalogs.products.metrics.ProductManagerPhaseExecutionTimeMetric.Labels
import com.faire.catalogs.products.metrics.ProductManagerPhaseExecutionTimeMetric.Operation
import com.faire.catalogs.products.metrics.ProductManagerPhaseExecutionTimeMetric.Phase
import com.faire.catalogs.products.metrics.ProductValidationLabelScope
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.ValidationPhase
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.catalogs.products.search.indexer.service.SearchableIndexedProductCalculator
import com.faire.catalogs.products.service.ProductVariationManager
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyEditor
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.jobs.ExternalApiProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.service.ProductTaxonomyTypeUpdater
import com.faire.catalogs.products.validation.service.ValidatedProductCreate
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.catalogs.products.validation.service.ValidatedProductUpdate
import com.faire.catalogs.products.validation.service.asValidatedOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireResult
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.MetricTracer
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.isDefaultOption
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.EventRecorder
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.StringTranslator
import com.faire.metrics.MetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.metrics.simpleTrackExecutionTimeV2
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.ProductCreationSource
import com.faire.product.ProductLifecycleStateSanitizer
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS
import com.faire.proto.data.Product.CreatedWith.EXTERNAL_API_V2
import com.faire.proto.data.Product.CreatedWith.WEB_BRIDGE_SINGLE_SCRAPE
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import com.faire.taxonomy.GptTagRegenerateRecord
import com.faire.taxonomy.GptTagRegenerateRecorder
import com.faire.testing.OpenForTesting
import com.faire.translator.client.LocalizationSourceLocaleContext
import com.google.protobuf.faire.FieldMask
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD
import java.time.Duration
import kotlin.random.Random
import com.faire.taxonomy.proto.GptTagRegenerateRecord as GptTagRegenerateRecordProto

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

private const val PRODUCT_MANAGER_AVAILABLE_UNITS_IDENTIFIER = "faire.product.manager.available_units_updated"
private const val PRODUCT_MANAGER_AVAILABLE_UNITS_CHANGE_SITE = "change_site"

// Only add sources whose callers are background workers: prediction runs inline here and can take
// seconds (SageMaker, plus the LLM fallback), so a user-facing source would block a request thread.
private val SYNCHRONOUS_PREDICTION_CREATED_WITH = setOf(
    BRAND_PORTAL_MULTIPLE_PRODUCTS,
    WEB_BRIDGE_SINGLE_SCRAPE,
)

private enum class AvailableUnitsChangeSite {
    CREATE,
    UPDATE,
}

/**
 * TODO (Raf):
 * We are currently migrating this class to use [ValidatedProductCreate] instead of [com.faire.proto.data.Product]
 * [ValidatedProductCreate] is a validated data class, which allows us to be confident that coupled fields are present,
 * and that non-nullable fields are not null, like they could be with a proto like [com.faire.proto.data.Product]
 *
 * Design doc: https://docs.google.com/document/d/1QunXpRRX88OuVZTOKkIPu-pgHJ0yKK1LRIWNTg6kP7c
 *
 * We are also looking for an opportunity to remove [com.faire.api.DataUpdateStrategy]
 */
internal data class ProductCreateResult(
    val product: Product,
    val wireResult: WireResult<Product>,
    val wasCreated: Boolean,
    val searchIndexData: SearchIndexSupplementalData,
)

/**
 * Result of a product update: the updated wire proto plus the in-transaction search-index sidecar.
 *
 * The sidecar is consumed by the post-write orchestrator to refresh the brand product search index.
 */
internal data class ProductUpdateResult(
    val product: Product,
    val wireResult: WireResult<Product>,
    val searchIndexData: SearchIndexSupplementalData,
)

/**
 * Bundles the product create transaction's outputs so post-commit work has access to both
 * the wire proto and a [SearchIndexSupplementalData] sidecar.
 *
 * The sidecar carries fields the `Product` wire proto does not cleanly represent — untranslated
 * names and option inventory quantities (read via [CombinedInventoryQuantityReader]). The search index
 * builder (FD-355100) will consume it to build an
 * [IndexedProduct][com.faire.catalogs.products.search.schemas.service.IndexedProduct] directly
 * from the transaction output, eliminating the redundant read-only re-fetch that the current
 * calculator-based path performs after commit.
 *
 * @property product The wire proto returned to callers and used for post-transaction work.
 * @property wasCreated `true` when a new product was inserted; `false` on idempotent no-op.
 * @property searchIndexData Supplemental data for the search index builder.
 */
private data class CreateTransactionResult(
    val product: Product,
    val wireResult: WireResult<Product>,
    val wasCreated: Boolean,
    val searchIndexData: SearchIndexSupplementalData,
)

@Singleton
@OpenForTesting
internal class ProductManager @Inject constructor(
    private val productFetcher: CatalogProductFetcher,
    private val variationManager: ProductVariationManager,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val productSaleStateManager: ProductSaleStateManager,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productOptionPriceManager: ProductOptionPriceManager,
    private val productOrderabilityCountsCalculator: ProductOrderabilityCountsCalculator,
    private val productValidator: ProductValidator,
    private val imageManipulator: ProductManagerImageManipulator,
    private val wireAdapter: WireAdapter,
    private val dbProductOptionFactory: DbCatalogProductOption.Factory,
    private val dbProductCustomizationFactory: DbCatalogProductCustomization.Factory,
    private val transactor: Transactor,
    private val eventPublisher: EventPublisher,
    private val eventRecorder: EventRecorder,
    private val dbProductFactory: DbCatalogProductFactory,
    private val productInformationAndAttributesUpdater: ProductInformationAndAttributesUpdater,
    private val brandProductPriceValidator: BrandProductPriceValidator,
    private val productOptionPhysicalMeasurementsFactory: DbCatalogPhysicalMeasurements.Factory,
    private val clock: Clock,
    private val metricsClient: MetricsClient,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val onHandProductInventoryService: OnHandProductInventoryService,
    private val newProductOptionFulfillmentStrategyInitializer: NewProductOptionFulfillmentStrategyInitializer,
    /**
     * Don't use localeKeyProvider.get() directly in this file. Instead, use [brandCatalogLocaleKeyProvider].
     * When a maker editor edits a product, localeKeyProvider.get() can return a language different than the brand's.
     * This causes the backend to treat product names and descriptions in the brand's language (e.g. French) as if they
     * were in the maker editor's language (probably English).
     * [brandCatalogLocaleKeyProvider] takes this into account, returning the brand owner's locale if the brand has an
     * owner.
     */
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val translationOverrideManager: ProductTranslationOverrideManager,
    private val sourceLocaleContext: LocalizationSourceLocaleContext,
    private val productTesterPriceManager: ProductTesterPriceManager,
    private val productCustomizationService: ProductCustomizationService,
    private val productOrderabilityCalculator: ProductOrderabilityCalculator,
    private val productTaxonomyEditor: ProductTaxonomyEditor,
    private val productOptionTariffCodeValidator: ProductOptionTariffCodeValidator,
    private val returnabilityUpdater: ReturnabilityUpdater,
    private val brandInvoiceProductChangeValidator: BrandInvoiceProductChangeValidator,
    private val jobPublisher: JobPublisher,
    private val productVariationAttributeEditor: ProductVariationAttributeEditor,
    private val gptTagRegenerateRecorder: GptTagRegenerateRecorder,
    private val prepackProductCollectionValidator: PrepackProductCollectionValidator,
    private val taxonomyPredictionEligibilityChecker: ProductTaxonomyTypePredictor.EligibilityChecker,
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val metricTracer: MetricTracer,
    private val inventorySignalSyncOrchestrator: InventorySignalSyncOrchestrator,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
    private val searchableIndexedProductCalculator: SearchableIndexedProductCalculator,
    private val catalogProductImageSelector: CatalogProductImageSelector,
    private val productLeadTimeWriter: ProductLeadTimeWriter,
    private val settings: Settings,
) {
    private fun maybeCreateProduct(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        validatedProductCreate: ValidatedProductCreate,
        dbBrand: DbCatalogBrand,
        source: ProductCreationSource,
        taxonomyTypeSourceStatus: Status,
    ): Pair<DbCatalogProduct, Boolean> {
        val product = validatedProductCreate.data

        val existingProduct = product.idempotenceToken?.let { idempotenceToken ->
            findExistingProductByIdempotenceTokenOrNull(session, dbBrand.token, idempotenceToken)
        }
        if (existingProduct != null) {
            return existingProduct to false
        }

        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(dbBrand.token)

        val dbProductVariationMap = variationManager.validateAndCreateProductVariationMap(
            session = session,
            productToken = productToken,
            brandToken = dbBrand.token,
            product = product,
            localeKey = localeKey,
        )

        val dbProduct = dbProductFactory.create(
            session = session,
            brandToken = dbBrand.token,
            dbVariationMap = dbProductVariationMap,
            productToken = productToken,
            product = validatedProductCreate,
            localeKey = localeKey,
        ).apply {
            returnabilityUpdater.updateNonReturnableReason(
                session = session,
                dbProduct = this,
                newName = product.name,
                newDescription = product.description,
                newTaxonomyType = product.taxonomyType?.token?.toToken(),
                catalogLocaleKey = localeKey,
                updateMask = FieldMaskTree.allFields<BrandProductUpdate>(),
                validatedOptions = product.validatedOptions,
            )

            if (product.saleState == Product.State.FOR_SALE) {
                setPublishedAndForSale(clock.currentDateTime())
            } else {
                states.unPublish()
            }
            setName(session, product.name!!, localeKey)
            setShortDescription(session, product.shortDescription, localeKey)
            setDescription(session, product.description, localeKey)
            sourceLocaleContext.setSourceLocale(this, localeKey)

            if (localeKey == LocaleKey.ENGLISH) {
                machineTranslatedEnglishName = product.name
                machineTranslatedEnglishDescription = product.description
            }

            val usdPrice = product.testerPrices.firstOrNull { price ->
                price.testerPrice?.currency?.toCurrencyUnit() == USD
            }
            if (usdPrice != null) {
                testerPriceCents = usdPrice.testerPrice!!.amountCents
            }

            orderability.unitMultiplier = product.unitMultiplier ?: 0L
            orderability.minOrderQuantity = InventoryQuantity.Quantity.get(product.minOrderQuantity ?: 0L)
            orderability.perStyleMinOrderQuantity =
                InventoryQuantity.Quantity.get(product.perStyleMinOrderQuantity ?: 0L)
            madeInCountry = Country.from(product.madeInCountry)

            val activeCatalogLocales by lazy {
                brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(dbBrand.token)
            }
            val internalTranslationOverrides = product.translationOverrides.mapNotNull { translationOverride ->
                if (product.shortDescription == null &&
                    translationOverride.fieldName == Product.TranslatableField.SHORT_DESCRIPTION.name &&
                    translationOverride.fieldValue?.isBlank() == true &&
                    LocaleKey.fromProto(translationOverride.locale!!) in activeCatalogLocales
                ) {
                    return@mapNotNull null
                }

                InternalTranslationOverride(
                    fieldName = translationOverride.fieldName!!,
                    localeKey = LocaleKey.fromProto(translationOverride.locale!!),
                    value = translationOverride.fieldValue,
                )
            }

            if (internalTranslationOverrides.isNotEmpty()) {
                translationOverrideManager.overrideTranslations(
                    session = session,
                    dbLocalizableEntity = this,
                    translationOverrides = internalTranslationOverrides,
                )
            }

            productTaxonomyEditor.createProductTaxonomy(
                session = session,
                productToken = this.token,
                taxonomyTypeToken = product.taxonomyType?.token?.toValidatedToken(),
                taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
            )

            if (product.makerBestSeller != null) {
                makerBestSeller = product.makerBestSeller == true
            }

            orderability.isPreorderable = product.preorderable ?: false

            brandAvailability.allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock ?: false
        }

        imageManipulator.linkImagesToEntity(session, dbProduct, product.images)
        productInformationAndAttributesUpdater.updateProductInformation(
            session,
            dbProduct,
            product.productInformation,
            localeKey,
        )
        updateProductAttributes(session, dbProduct, product.attributeValues, localeKey)

        dbProduct.brandAvailability.keepActivePastOrderByDate = product.keepActivePastOrderByDate

        productOrderabilityCalculator.setProductOrderabilityFields(
            session = session,
            dbProduct = dbProduct,
            product = product,
            createdWith = source.createdWith,
            updateMask = FieldMaskTree.allFields(),
        )

        // In the future - options will be produced here

        // We add options if the product is created with options.
        // Removing and editing requires separated API calls.
        if (product.validatedOptions.isNotEmpty()) {
            // Create all options
            val validatedTariffCodes = productOptionTariffCodeValidator.validateTariffCodes(
                options = product.validatedOptions.map { it.option },
            )
            for (validatedOption in product.validatedOptions) {
                val dbOption = createProductOption(
                    session = session,
                    dbProduct = dbProduct,
                    dbBrand = dbBrand,
                    validatedOption = validatedOption,
                    source = source,
                    catalogLocaleKey = localeKey,
                    validatedTariffCodes = validatedTariffCodes,
                )
                dbProduct.addOption(dbOption)
            }

            upsertTesterPrices(session, dbProduct, product.testerPrices)
        }

        // set state after building the options
        // post-create validation will ensure the product was created in a valid state.
        if (product.merchandisingType == CUSTOM) {
            dbProduct.setCustomAndDeleted()
            productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)
        } else {
            productLifecycleStateService.setCreatedProductLifecycleState(
                session,
                dbProduct,
                product.lifecycleState,
                source,
            )
            // FIXME (Raf): this prevents a weird edge case where a newly created product is NOT_FOR_SALE + PUBLISHED
            //    the problem will go away once we get rid of NOT_FOR_SALE
            productSaleAndOrderabilityRecomputer.recompute(
                session = session,
                dbProduct = dbProduct,
                shouldNotifyBackInStock = false,
            )
            productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
        }

        if (product.merchandisingType != null) {
            dbProduct.merchandisingType = product.merchandisingType!!
        }

        if (product.merchandisingType == Product.MerchandisingType.DISPLAY) {
            // Display products are _not_ returnable, thus we set the non-returnable reason
            dbProduct.updateNonReturnableReason(Product.NonReturnableReason.DISPLAY_PRODUCT)
        }

        val customizations = product.customizationsToWrite()
        // Forces the lazy `customizations` Hibernate collection to initialize from the DB (empty, since
        // dbProduct was just created) before any addCustomization() call below. Without this, creating more
        // than one customization in the same request can trigger a lazy re-fetch mid-loop that merges DB
        // rows into the manually-populated collection, duplicating entries.
        dbProduct.getCustomizationsIncludingInactive()
        for (customization in customizations) {
            brandProductPriceValidator.validateCustomizationCharges(customization)

            dbProductCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = customization,
                localeKey = localeKey,
            )
        }

        // useful to have translations when creating a product and including it in creation response
        dbProduct.updateTranslations(session)

        eventPublisher.publish(
            ProductCreationEvent(
                token = dbProduct.token,
                time = clock.currentDateTime(),
                source = source,
                brandToken = dbBrand.token,
            ),
        )

        return session.update(dbProduct) to true
    }

    /**
     * Applies validated product and option changes to a managed [DbCatalogProduct].
     *
     * This mutation helper does not establish Product Change History attribution and does not flush. Callers that need
     * attributed history must run it inside [ProductChangeSourceContext.withChangeSource] and flush inside that same
     * boundary before converting or validating Hibernate-managed updatedAt/version state.
     *
     * [validatedProduct] may include merged option context for validation and returnability. Existing option mutation is
     * bounded by [requestedExistingOptionTokens] so options merged only for context are not written back.
     */
    fun applyProductUpdateInSession(
        session: WriteSession,
        validatedProduct: ValidatedProductData,
        dbProduct: DbCatalogProduct,
        pricesStrategy: DataUpdateStrategy,
        source: ProductCreationSource? = null,
        brandToken: Token<BRAND>,
        catalogLocaleKey: LocaleKey,
        taxonomyTypeSourceStatus: Status? = null,
        updateMask: FieldMaskTree<BrandProductUpdate>,
        requestedExistingOptionTokens: Set<Token<PRODUCT_OPTION>>,
        requiresProductStateRecomputation: Boolean,
    ) {
        val initialProductVersion = dbProduct.version

        returnabilityUpdater.updateNonReturnableReason(
            session = session,
            dbProduct = dbProduct,
            newName = validatedProduct.name,
            newDescription = validatedProduct.description,
            newTaxonomyType = validatedProduct.taxonomyType?.token?.toToken(),
            catalogLocaleKey = catalogLocaleKey,
            updateMask = updateMask,
            validatedOptions = validatedProduct.validatedOptions,
        )

        if (updateMask.contains(BrandProductUpdate::variationMap) && validatedProduct.variationMap == null) {
            logger.info("Found product update request without specifying variationMap")
        }

        ProductVariationMapUpdateMaskValidator.validateForVariationMapUpdate(
            productUpdateMask = updateMask,
            requestedVariationMap = validatedProduct.variationMap,
            currentVariationValuesByEntryName = dbProduct.variationMap.entries.associate { it.name to it.values },
            options = validatedProduct.validatedOptions,
            requestedExistingOptionTokens = requestedExistingOptionTokens,
        )

        // TODO: move this to the validated product, although awkwardly it's doing more validation
        variationManager.validateAndUpdateProductVariationMap(
            session,
            dbProduct,
            validatedProduct,
            catalogLocaleKey,
            updateMask,
        )

        brandInvoiceProductChangeValidator.checkForPreorderChangesWhenProductInBrandInvoiceWithoutOrder(
            session = session,
            validatedProductData = validatedProduct,
            dbProduct = dbProduct,
            updateMask = updateMask,
        )

        if (updateMask.contains(BrandProductUpdate::preorderable) && validatedProduct.preorderable != null) {
            dbProduct.orderability.isPreorderable = validatedProduct.preorderable!!
        }

        if (updateMask.contains(BrandProductUpdate::keepActivePastOrderByDate)) {
            dbProduct.brandAvailability.keepActivePastOrderByDate = validatedProduct.keepActivePastOrderByDate
        }

        productOrderabilityCalculator.setProductOrderabilityFields(
            session = session,
            dbProduct = dbProduct,
            product = validatedProduct,
            createdWith = source?.createdWith,
            updateMask = updateMask,
        )

        // TODO: this looks like validation and belongs in a validator
        if (updateMask.contains(BrandProductUpdate::lifecycleState) && validatedProduct.lifecycleState == PUBLISHED) {
            if (dbProduct.states.isDeleted) {
                throw badRequest(stringTranslator.get(catalogLocaleKey, "product_manager.errors.activate_deleted"))
            }
            if (validatedProduct.validatedOptions.isEmpty() && dbProduct.getNonDeletedOptions().isEmpty()) {
                throw badRequest(stringTranslator.get(catalogLocaleKey, "product_manager.errors.activate_no_options"))
            }
            if (!dbProduct.states.isPublished && validatedProduct.images.isEmpty() && dbProduct.images.isEmpty()) {
                throw badRequest(stringTranslator.get(catalogLocaleKey, "product_manager.errors.activate_no_images"))
            }
        }

        val previousName = dbProduct.getUntranslatedName()
        val newProductName = if (updateMask.contains(BrandProductUpdate::name)) {
            validatedProduct.name
        } else {
            null
        }
        if (newProductName != null) {
            dbProduct.setName(session, newProductName, catalogLocaleKey)
            sourceLocaleContext.setSourceLocale(dbProduct, LocalizableField.PRODUCTS__NAME, catalogLocaleKey)

            if (catalogLocaleKey == LocaleKey.ENGLISH) {
                dbProduct.machineTranslatedEnglishName = validatedProduct.name
            }
        }

        if (updateMask.contains(BrandProductUpdate::shortDescription) && validatedProduct.shortDescription != null) {
            dbProduct.setShortDescription(
                session,
                validatedProduct.shortDescription,
                catalogLocaleKey,
            )
            sourceLocaleContext.setSourceLocale(dbProduct, LocalizableField.PRODUCTS__SHORT_DESCRIPTION, catalogLocaleKey)
        }
        val previousDescription = dbProduct.description
        if (updateMask.contains(BrandProductUpdate::description) && validatedProduct.description != null) {
            dbProduct.setDescription(
                session,
                validatedProduct.description,
                catalogLocaleKey,
            )
            sourceLocaleContext.setSourceLocale(dbProduct, LocalizableField.PRODUCTS__DESCRIPTION, catalogLocaleKey)

            if (catalogLocaleKey == LocaleKey.ENGLISH) {
                dbProduct.machineTranslatedEnglishDescription = validatedProduct.description
            }
        }

        val internalTranslationOverrides = if (updateMask.contains(BrandProductUpdate::translationOverrides)) {
            validatedProduct.translationOverrides.map { translationOverride ->
                InternalTranslationOverride(
                    fieldName = translationOverride.fieldName!!,
                    localeKey = LocaleKey.fromProto(translationOverride.locale!!),
                    value = translationOverride.fieldValue,
                )
            }
        } else {
            listOf()
        }

        if (internalTranslationOverrides.isNotEmpty()) {
            translationOverrideManager.overrideTranslations(
                session = session,
                dbLocalizableEntity = dbProduct,
                translationOverrides = internalTranslationOverrides,
            )
        }

        if (updateMask.contains(BrandProductUpdate::testerPrices) && validatedProduct.testerPrices.isNotEmpty()) {
            val usdPrice = validatedProduct.testerPrices.firstOrNull { price ->
                price.testerPrice?.currency?.toCurrencyUnit() == USD
            }

            if (usdPrice != null) {
                dbProduct.testerPriceCents = usdPrice.testerPrice!!.amountCents
            }
        }

        if (updateMask.contains(BrandProductUpdate::unitMultiplier) && validatedProduct.unitMultiplier != null) {
            dbProduct.orderability.unitMultiplier = validatedProduct.unitMultiplier!!
        }
        if (updateMask.contains(BrandProductUpdate::minOrderQuantity) && validatedProduct.minOrderQuantity != null) {
            dbProduct.orderability.minOrderQuantity =
                InventoryQuantity.Quantity.get(validatedProduct.minOrderQuantity!!)
        }

        if (updateMask.contains(BrandProductUpdate::perStyleMinOrderQuantity) &&
            validatedProduct.perStyleMinOrderQuantity != null
        ) {
            dbProduct.orderability.perStyleMinOrderQuantity = InventoryQuantity.Quantity.get(
                validatedProduct.perStyleMinOrderQuantity!!,
            )
        }

        if (updateMask.contains(BrandProductUpdate::makerBestSeller) &&
            validatedProduct.makerBestSeller != null
        ) {
            dbProduct.makerBestSeller = validatedProduct.makerBestSeller == true
        }

        // Moved the product taxonomy update part to be above the product information update because we need to
        // get the current taxonomy type in the product information update function.
        val previousTypeToken = dbProduct.taxonomyTypeToken?.id
        if (updateMask.contains(BrandProductUpdate::taxonomyType)) {
            productTaxonomyEditor.updateProductTaxonomy(
                session = session,
                productToken = dbProduct.token,
                taxonomyTypeToken = validatedProduct.taxonomyType?.token?.toValidatedToken(),
                taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
                productCreationSource = source,
            )
        }

        maybeStoreProductToRegenerateAttributeValues(
            dbProductToken = dbProduct.token.id,
            previousProductName = previousName,
            previousProductDescription = previousDescription,
            previousProductTypeToken = previousTypeToken,
            newProductName = dbProduct.getUntranslatedName(),
            newProductDescription = dbProduct.description,
            newProductTypeToken = dbProduct.taxonomyTypeToken?.id,
        )

        if (updateMask.contains(BrandProductUpdate::images)) {
            imageManipulator.linkImagesToEntity(session, dbProduct, validatedProduct.images)
        }

        if (updateMask.contains(BrandProductUpdate::productInformation)) {
            productInformationAndAttributesUpdater.updateProductInformation(
                session,
                dbProduct,
                validatedProduct.productInformation,
                catalogLocaleKey,
            )
        }
        if (updateMask.contains(BrandProductUpdate::attributeValues)) {
            updateProductAttributes(session, dbProduct, validatedProduct.attributeValues, catalogLocaleKey)
        }

        if (updateMask.contains(BrandProductUpdate::madeInCountry) && validatedProduct.madeInCountry != null) {
            dbProduct.madeInCountry = Country.from(validatedProduct.madeInCountry)
        }

        // This affects whether options can be FOR_SALE, so must be set before updating options
        if (updateMask.contains(BrandProductUpdate::allowSalesWhenOutOfStock) &&
            validatedProduct.allowSalesWhenOutOfStock != null
        ) {
            dbProduct.brandAvailability.allowSalesWhenOutOfStock = validatedProduct.allowSalesWhenOutOfStock!!
        }

        val validatedOptionMutations = if (updateMask.contains(BrandProductUpdate::options)) {
            if (shouldUpdateAllOptionsForProductLevelChange(updateMask)) {
                validatedProduct.validatedOptions
            } else {
                validatedProduct.validatedOptions.filter { validatedOption ->
                    val optionToken = validatedOption.option.token?.toToken<PRODUCT_OPTION>()
                    optionToken == null || optionToken in requestedExistingOptionTokens
                }
            }
        } else {
            listOf()
        }

        // NOTE: Updating product options can overwrite product activity and backorder dates.
        // Any user-requested updates of these fields must be performed after options are updated
        val settledCombinedAvailableQuantities = if (updateMask.contains(BrandProductUpdate::options)) {
            applyOptionMutations(
                session = session,
                dbProduct = dbProduct,
                validatedOptionMutations = validatedOptionMutations,
                pricesStrategy = pricesStrategy,
                source = source,
                catalogLocaleKey = catalogLocaleKey,
            )
        } else if (requiresProductStateRecomputation) {
            recomputeOptionStatesWithoutOptionUpdates(session, dbProduct)
        } else {
            mapOf()
        }

        if (updateMask.contains(BrandProductUpdate::testerPrices)) {
            upsertTesterPrices(session, dbProduct, validatedProduct.testerPrices)
        }

        if (updateMask.contains(BrandProductUpdate::customizations)) {
            val customizations = validatedProduct.customizationsToWrite()
            if (customizations.filterNot { it.active == false }.isNotEmpty() &&
                dbProduct.getNonDeletedOptions().any { it.orderability.soldInPrePacks }
            ) {
                throw badRequest("Products sold as prepacks cannot have customizations")
            }

            // Eagerly forces the lazy `customizations` Hibernate collection to initialize from the DB before
            // any addCustomization() call below (in the create branch of the loop). Without this, creating
            // more than one new customization in the same request can trigger a lazy re-fetch mid-loop that
            // merges DB rows into the manually-populated collection, duplicating entries.
            dbProduct.getCustomizationsIncludingInactive()

            val customizationsInRequestOrder = customizations.map { customization ->
                if (customization.token != null) {
                    updateCustomization(session, dbProduct, customization, catalogLocaleKey)
                } else {
                    createCustomization(session, dbProduct, customization, catalogLocaleKey)
                }
            }
            dbProduct.reorderCustomizations(customizationsInRequestOrder)

            if (!dbProduct.hasActiveCustomizations()) {
                productLeadTimeWriter.applyLeadTimeConfig(
                    session = session,
                    productToken = dbProduct.token,
                    leadTimeConfig = null,
                )
            }
        }

        if ((
                (updateMask.contains(BrandProductUpdate::state) && validatedProduct.saleState == DELETED) ||
                    (
                        updateMask.contains(BrandProductUpdate::lifecycleState) &&
                            validatedProduct.lifecycleState == SOFT_DELETED
                        )
                ) &&
            dbProduct.states.lifecycleState != SOFT_DELETED
        ) {
            throw badRequest("Cannot delete a Product with an update!")
        }

        // Set after updating options.
        // The product's sale state is a roll-up of its option states, so it must be recomputed
        // after any update that may have changed an option's sale state - not only when the
        // lifecycle state changes. When lifecycleState is in the mask, updateProductLifecycleState
        // already recomputes sale state and orderability internally; otherwise recompute both
        // together so the product reflects option-level changes from this update.
        val shouldNotifyBackInStock = !dbProduct.states.isForSale
        if (updateMask.contains(BrandProductUpdate::lifecycleState)) {
            productLifecycleStateService.updateProductLifecycleState(
                session = session,
                dbProduct = dbProduct,
                state = validatedProduct.lifecycleState ?: dbProduct.states.lifecycleState,
                shouldNotifyBackInStock = shouldNotifyBackInStock,
                productCreationSource = source,
            )
        } else if (requiresProductStateRecomputation) {
            productSaleAndOrderabilityRecomputer.recompute(session, dbProduct, shouldNotifyBackInStock)
        }
        if (requiresProductStateRecomputation) {
            productBrandAvailabilityManager.recomputeProductAvailability(
                session = session,
                dbProduct = dbProduct,
                availableQuantities = settledCombinedAvailableQuantities,
            )
        }

        val fieldsAffectingOrderability = listOf(
            BrandProductOptionUpdate::orderabilityType,
            BrandProductOptionUpdate::state,
            BrandProductOptionUpdate::lifecycleState,
        )
        if (updateMask.contains(BrandProductUpdate::options) &&
            validatedOptionMutations.any { option ->
                fieldsAffectingOrderability.any { field -> option.updateMask.contains(field) }
            }
        ) {
            // If we update option orderability, we need to update the product orderability counts if
            // new/changed options change orderability.
            productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)
        }
        dbProduct.maybeSetFirstPurchasableAt(clock.currentDateTime())

        session.update(dbProduct)

        if (source?.createdWith != null) {
            eventPublisher.publish(
                ProductUpdateSourceEvent(
                    productToken = dbProduct.token,
                    source = source,
                    updatedProductVersion = initialProductVersion,
                    productUpdatedAt = clock.currentDateTime(),
                    brandToken = brandToken,
                ),
            )
        }
    }

    private fun ValidatedProductData.customizationsToWrite(): List<ProductCustomization> =
        customizationsV2?.let { ProductCustomizationsV2Converter.v2ToV1(it) } ?: customizations

    private fun shouldUpdateAllOptionsForProductLevelChange(
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ): Boolean {
        return updateMask.contains(BrandProductUpdate::allowSalesWhenOutOfStock) ||
            updateMask.contains(BrandProductUpdate::minOrderQuantity) ||
            updateMask.contains(BrandProductUpdate::unitMultiplier) ||
            updateMask.contains(BrandProductUpdate::perStyleMinOrderQuantity)
    }

    private fun maybeStoreProductToRegenerateAttributeValues(
        dbProductToken: String,
        previousProductName: String,
        previousProductDescription: String?,
        previousProductTypeToken: String?,
        newProductName: String,
        newProductDescription: String?,
        newProductTypeToken: String?,
    ) {
        // Check if one of these three fields changed
        val nameUpdate = (previousProductName != newProductName)
        val descUpdate = (previousProductDescription != newProductDescription)
        val typeTokenUpdate = (previousProductTypeToken != newProductTypeToken)

        // If at least one of the previous fields changed, then store this product to tag regeneration
        if (nameUpdate || descUpdate || typeTokenUpdate) {
            gptTagRegenerateRecorder.addRecord(
                GptTagRegenerateRecord(
                    productToken = dbProductToken,
                    attributeToken = null,
                    reason = GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE,
                    createdAt = clock.currentInstant(),
                    triggeredAt = clock.currentInstant(),
                    taxonomyTypeToken = null,
                ),
            )
        }
    }

    private fun updateProductAttributes(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        catalogLocaleKey: LocaleKey,
    ) {
        productInformationAndAttributesUpdater.updateProductAttributes(
            session = session,
            dbProduct = dbProduct,
            attributesAndValues = attributeValues,
            source = ProductAttributeValueSource.BRAND_TAG,
            localeKey = catalogLocaleKey,
        )

        jobPublisher.publish(
            UpdateProductVariationAttributeValuesJob(
                productToken = dbProduct.token,
                brandToken = dbProduct.brandToken,
                attributeSetVersion = productVariationAttributeEditor.getOrCreateOptimisticVersionLock(
                    session,
                    dbProduct,
                ),
                localeKey = catalogLocaleKey,
            ),
            /**
             * Publish the job with a delay to decrease the odds that this job will collide with brand writes.
             * This uses a delay of between 10..15 minutes because 10 seems like a reasonable delay in case of retries,
             * and 15 is the max supported by SQS.
             */
            delay = Duration.ofMinutes(Random.nextLong(10, 15)),
        )
    }

    private fun applyOptionMutations(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        validatedOptionMutations: List<ValidatedProductOptionData>,
        pricesStrategy: DataUpdateStrategy,
        source: ProductCreationSource?,
        catalogLocaleKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val currentDbOptionsMap = dbProduct.optionsIncludingDeleted.associateBy { it.token }
        val (validatedUpdates, validatedCreates) = validatedOptionMutations.partition { it.option.token != null }
        val validatedProtoDbOptionPairs =
            validatedUpdates.map { it to currentDbOptionsMap.getValue(it.option.token!!.toToken()) }
        val validatedTariffCodes = productOptionTariffCodeValidator.validateTariffCodes(
            options = validatedOptionMutations.map { it.option },
        )
        val updatedOptionCombinedAvailableQuantities = updateExistingOptions(
            session = session,
            validatedProtoDbOptionPairs = validatedProtoDbOptionPairs,
            pricesStrategy = pricesStrategy,
            source = source,
            validatedTariffCodes = validatedTariffCodes,
        )
        for (validatedOption in validatedCreates) {
            addOptionInternal(session, dbProduct, validatedOption, source, catalogLocaleKey, validatedTariffCodes)
        }
        return updatedOptionCombinedAvailableQuantities
    }

    private fun addOptionInternal(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        validatedOption: ValidatedProductOptionData,
        source: ProductCreationSource?,
        catalogLocaleKey: LocaleKey,
        validatedTariffCodes: Map<String, String?>,
    ): DbCatalogProductOption {
        val dbOption = createProductOption(
            session = session,
            dbProduct = dbProduct,
            dbBrand = BrandQueries.findByToken(session, dbProduct.brandToken),
            validatedOption = validatedOption,
            source = source,
            catalogLocaleKey = catalogLocaleKey,
            validatedTariffCodes = validatedTariffCodes,
        )
        dbProduct.addOption(dbOption)
        return dbOption
    }

    /**
     * When `options` isn't in the update mask, the per-option loop ([updateExistingOptions]) is skipped, so
     * product-level fields that affect option sale state / availability (allowSalesWhenOutOfStock, minOrderQuantity,
     * unitMultiplier, perStyleMinOrderQuantity) never reach the options. Re-derive each option's sale state and
     * availability so the product roll-ups see settled option states.
     *
     * Returns the available inventory it read, so the product-level recomputes can reuse it.
     */
    private fun recomputeOptionStatesWithoutOptionUpdates(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val combinedAvailableQuantities = combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
            session = session,
            productOptionTokens = dbProduct.getNonDeletedOptions().mapToSet { it.token },
        )
        productSaleStateManager.recomputeOptionSaleStates(
            session = session,
            dbProduct = dbProduct,
            availableQuantities = combinedAvailableQuantities,
        )
        productBrandAvailabilityManager.recomputeOptionAvailabilities(
            session = session,
            dbProduct = dbProduct,
            availableQuantities = combinedAvailableQuantities,
        )
        return combinedAvailableQuantities
    }

    /**
     * Returns the available inventory of the updated options, read after this update's inventory writes, so the
     * product-level recomputes can reuse it.
     */
    private fun updateExistingOptions(
        session: WriteSession,
        validatedProtoDbOptionPairs: Collection<Pair<ValidatedProductOptionData, DbCatalogProductOption>>,
        pricesStrategy: DataUpdateStrategy,
        source: ProductCreationSource?,
        validatedTariffCodes: Map<String, String?>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        updateOptionMeasurements(session, validatedProtoDbOptionPairs)
        resetOptionAvailableUnits(session, validatedProtoDbOptionPairs, source)
        val combinedAvailableQuantities = combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
            session = session,
            productOptionTokens = validatedProtoDbOptionPairs.mapToSet { (_, dbOption) -> dbOption.token },
        )

        for ((validatedOption, dbOption) in validatedProtoDbOptionPairs) {
            val option = validatedOption.option
            val updateMask = validatedOption.updateMask

            val dbProduct = dbOption.product.accessReplicatedAsNotNull()

            if (updateMask.contains(BrandProductOptionUpdate::brandCode)) {
                dbOption.brandCode = option.brandCode
            }

            if (updateMask.contains(BrandProductOptionUpdate::gtin)) {
                dbOption.globalTradeItemNumber = validatedOption.globalTradeItemNumber
            }

            if (updateMask.contains(BrandProductOptionUpdate::hasTesters) && option.hasTesters != null) {
                if (option.hasTesters == true && dbOption.orderability.soldInPrePacks) {
                    throw badRequest("Options sold as prepacks cannot have testers")
                }
                dbOption.hasTesters = (option.hasTesters == true)
            }

            if (updateMask.contains(BrandProductOptionUpdate::variations)) {
                val dbOptionVariations = dbOption.getOrderedVariations()
                if (option.variations.isEmpty() && dbOptionVariations.isNotEmpty()) {
                    dbProductOptionFactory.setVariations(session, dbOption, listOf())
                } else if (option.variations.isNotEmpty()) {
                    val variations = variationManager.sanitizeVariationCasing(
                        session,
                        dbOptionVariations,
                        option.variations,
                    )

                    dbProductOptionFactory.setVariations(session, dbOption, variations)
                }
            }

            val isDefaultOption = if (updateMask.contains(BrandProductOptionUpdate::variations)) {
                option.isDefaultOption()
            } else {
                dbOption.isDefaultOption()
            }
            // The default option is not permitted to have images.
            // For historical reasons, rather than returning a bad request, we ignore images if they're provided on
            // the default option.
            if ((updateMask.contains(BrandProductOptionUpdate::images) && option.images.isEmpty()) ||
                isDefaultOption
            ) {
                dbOption.setImages(setOf())
            } else if (updateMask.contains(BrandProductOptionUpdate::images)) {
                imageManipulator.linkImagesToEntity(session, dbOption, option.images)
            }

            if (updateMask.contains(BrandProductOptionUpdate::tariffCode) && option.tariffCode != null) {
                dbOption.tariffCode = productOptionTariffCodeValidator.validateTariffCode(
                    option = option,
                    currentTariffCode = dbOption.tariffCode,
                    validatedTariffCodes = validatedTariffCodes,
                )
            }

            // should infer notify back in stock before sale status is modified
            val shouldNotifyBackInStock = !dbOption.states.isForSale
            val combinedAvailableQuantity = combinedAvailableQuantities.getValue(dbOption.token)
            if (updateMask.contains(BrandProductOptionUpdate::lifecycleState)) {
                productLifecycleStateService.updateOptionLifecycleState(
                    session = session,
                    dbOption = dbOption,
                    lifecycleState = option.lifecycleState,
                    availableQuantity = combinedAvailableQuantity,
                )
            }

            val mergedBackorderedUntilDate =
                if (updateMask.contains(BrandProductOptionUpdate::backorderedUntilDate)) {
                    option.backorderedUntilDate
                } else {
                    dbOption.states.backorderedUntilDate?.millis
                }
            // TODO(FD-349109) This looks like it duplicates updateOptionLifecycleState (above),
            // which also recomputes the sale state when it publishes the option - but that only runs when
            // lifecycleState is in the option's update mask. For option updates that change inventory/backorder
            // without a lifecycle change, this is the only place the option's sale state is recomputed; removing it
            // would leave the sale state stale. We should make these side effects explicit.
            if (dbOption.states.isPublished) {
                productSaleStateManager.maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbOption,
                    backorderedUntilDate = mergedBackorderedUntilDate,
                    shouldNotifyBackInStock = shouldNotifyBackInStock,
                    availableQuantity = combinedAvailableQuantity,
                )
            }

            if (updateMask.contains(BrandProductOptionUpdate::prices)) {
                // we require information of the updated lifecycle state when updating prices
                // TODO (btruhand, 2022-07-11): perform validation using updated lifecycle state
                // higher up in stack call
                productOptionPriceManager.createOrUpdatePrices(
                    session,
                    dbOption,
                    validatedOption.prices,
                    pricesStrategy,
                )
            }

            productBrandAvailabilityManager.recomputeProductOptionAvailability(
                session = session,
                dbProduct = dbProduct,
                dbProductOption = dbOption,
                backorderedUntilDate = mergedBackorderedUntilDate?.toDateTime(),
                availableQuantity = combinedAvailableQuantity,
            )

            productOrderabilityCalculator.setProductOptionOrderabilityFields(
                session = session,
                protoOption = option,
                dbProduct = dbProduct,
                dbProductOption = dbOption,
                createdWith = source?.createdWith,
                updateMask = updateMask,
            )

            session.update(dbOption)
        }
        return combinedAvailableQuantities
    }

    /**
     * Should update both the item and case measurements of options
     */
    private fun updateOptionMeasurements(
        session: WriteSession,
        validatedProtoDbOptionPairs: Collection<Pair<ValidatedProductOptionData, DbCatalogProductOption>>,
    ) {
        val (pairsToCreateCaseMeasurements, pairsToUpdateCaseMeasurements) = validatedProtoDbOptionPairs
            .asSequence()
            .filter { (inputOption, _) ->
                inputOption.updateMask.contains(BrandProductOptionUpdate::caseMeasurements) &&
                    inputOption.option.caseMeasurements != null
            }
            .partition { (_, dbProductOption) -> dbProductOption.caseMeasurements == null }

        // create case measurements for existing options if it currently does not have one
        for ((input, dbProductOptionToCreateCaseMeasurementsFor) in pairsToCreateCaseMeasurements) {
            dbProductOptionToCreateCaseMeasurementsFor.createCaseMeasurements(
                session = session,
                physicalMeasurementsFactory = productOptionPhysicalMeasurementsFactory,
                measurements = input.option.caseMeasurements,
            )
        }

        val itemMeasurementUpdatesById = validatedProtoDbOptionPairs
            .asSequence()
            .filter { (inputOption, _) ->
                inputOption.updateMask.contains(BrandProductOptionUpdate::measurements) &&
                    inputOption.option.measurements != null
            }
            .associate { (inputOption, dbProductOption) ->
                dbProductOption.physicalMeasurements.id to inputOption.option.measurements!!
            }
        val optionItemAndCaseMeasurementsToUpdateByIds = itemMeasurementUpdatesById +
            pairsToUpdateCaseMeasurements.associate {
                it.second.caseMeasurements!!.id to it.first.option.caseMeasurements!!
            }

        if (optionItemAndCaseMeasurementsToUpdateByIds.isNotEmpty()) {
            productOptionPhysicalMeasurementsFactory.updateMeasurements(
                session,
                optionItemAndCaseMeasurementsToUpdateByIds,
            )
        }
    }

    /**
     * Applies requested `availableUnits` for every option before the per-option loop, so the loop can read all
     * options' inventory in one query and still see these writes. Each reset touches only its own option's
     * inventory, so running them ahead of the loop doesn't change what any option's sale state or availability sees.
     */
    private fun resetOptionAvailableUnits(
        session: WriteSession,
        validatedProtoDbOptionPairs: Collection<Pair<ValidatedProductOptionData, DbCatalogProductOption>>,
        source: ProductCreationSource?,
    ) {
        for ((validatedOption, dbOption) in validatedProtoDbOptionPairs) {
            val availableUnits = validatedOption.option.availableUnits
            if (!validatedOption.updateMask.contains(BrandProductOptionUpdate::availableUnits) || availableUnits == null) {
                continue
            }
            metricsClient.incrementCounter(
                PRODUCT_MANAGER_AVAILABLE_UNITS_IDENTIFIER,
                SafeMetricLabel(
                    PRODUCT_MANAGER_AVAILABLE_UNITS_CHANGE_SITE,
                    AvailableUnitsChangeSite.UPDATE,
                ),
            )
            onHandProductInventoryService.resetAvailableUnits(
                session = session,
                brandToken = dbOption.brandToken,
                productToken = dbOption.productToken,
                productOptionToken = dbOption.token,
                availableQuantity = InventoryQuantity.fromNullableLong(availableUnits),
                changeSource = source,
            )
        }
    }

    @Trace
    fun createProduct(
        product: BrandProductUpdate,
        source: ProductCreationSource,
    ): Product {
        return createProductWithResult(product, source).product
    }

    @Trace
    fun createProductWithResult(
        product: BrandProductUpdate,
        source: ProductCreationSource,
    ): ProductCreateResult {
        check(!transactor.inTransaction())

        return traceProductManagerPhase(Operation.CREATE, Phase.TOTAL) {
            val combinedWrapper = combineWrappers<ProductCreateResult>(
                { metricsClient.simpleTrackExecutionTimeV2("createProduct", task = it) },
                { productChangeSourceContext.withChangeSource(source, block = it) },
            )

            combinedWrapper {
                require(product.token == null)

                val brandToken = product.brandToken!!.toToken<BRAND>()

                // Step 1: Normalize image tokens — ensures images belong to this entity, not another product.
                // Must happen before validation so the validator sees the correct token set.
                val productWithResolvedImages = traceProductManagerPhase(
                    Operation.CREATE,
                    Phase.RESOLVE_EXISTING_IMAGES,
                ) {
                    imageManipulator.resolveExistingImages(
                        brandProductUpdate = product,
                        ownerUserToken = source.createdByUserToken,
                    )
                }

                val preCreateOutcome = traceProductManagerPhase(
                    Operation.CREATE,
                    Phase.VALIDATE_INPUT,
                ) {
                    val outcome = productValidator.validateInputProductForCreateWithResult(
                        product = productWithResolvedImages,
                        productCreationSource = source,
                    )
                    if (outcome.validationResult.hasErrors) {
                        ProductValidationRecorder.recordBestEffort(
                            operation = ProductValidationLabelScope.Operation.CREATE,
                            validationPhase = ValidationPhase.PRE_CREATE,
                            lifecycleState = productWithResolvedImages.lifecycleState,
                            brandToken = brandToken,
                            productToken = null,
                            productCreationSource = source,
                            validationResult = outcome.validationResult,
                        )
                        outcome.validationResult.throwIfErrors()
                    }
                    outcome
                }
                val validatedProduct = preCreateOutcome.value

                val replayedCreate = findReplayedCreateOrNull(brandToken, validatedProduct.data.idempotenceToken)
                if (replayedCreate != null) {
                    return@combinedWrapper replayedCreate
                }

                ProductValidationRecorder.recordBestEffort(
                    operation = ProductValidationLabelScope.Operation.CREATE,
                    validationPhase = ValidationPhase.PRE_CREATE,
                    lifecycleState = productWithResolvedImages.lifecycleState,
                    brandToken = brandToken,
                    productToken = null,
                    productCreationSource = source,
                    validationResult = preCreateOutcome.validationResult,
                )

                // Step 2: Create/update images via the backend service. Must happen outside the transaction to RPC to backend.
                val validatedProductWithImages = validatedProduct.copy(
                    data = traceProductManagerPhase(
                        Operation.CREATE,
                        Phase.PRE_TRANSACTION_IMAGES,
                    ) {
                        imageManipulator.createAndUpdateImagesForProductData(
                            productData = validatedProduct.data,
                            productToken = null,
                            productUpdateMask = FieldMaskTree.allFields(),
                        )
                    },
                )

                val newProductToken = Token.generate<PRODUCT>()
                val createResult = traceProductManagerPhase(
                    Operation.CREATE,
                    Phase.TRANSACTION,
                ) {
                    ProductValidationRecorder.runTransactionWithPostUpdateRecording(
                        transactor = transactor,
                        operation = ProductValidationLabelScope.Operation.CREATE,
                        productCreationSource = source,
                    ) { session, capturePostUpdateSnapshot ->
                        val dbBrand = BrandQueries.findByToken(session, brandToken)
                        val (dbProduct, maybeCreated) = maybeCreateProduct(
                            session = session,
                            productToken = newProductToken,
                            validatedProductCreate = validatedProductWithImages,
                            dbBrand = dbBrand,
                            source = source,
                            taxonomyTypeSourceStatus = SPECIFIED_BY_BRAND,
                        )

                        // Write all content to the database, such that we can validate the product in the same transaction.
                        session.flush()

                        // Do final validation inside the transaction in case we need to roll back.
                        val wireResult = wireAdapter.toWireResult(dbProduct)
                        val postUpdateProduct = ProductPostUpdateValidation.toBrandProductUpdate(wireResult)
                        val postUpdateValidationResult = productValidator.validateProductPostUpdateWithResult(
                            product = postUpdateProduct,
                            productCreationSource = source,
                        )
                        capturePostUpdateSnapshot(
                            ProductValidationRecorder.PostUpdateValidationSnapshot(
                                lifecycleState = postUpdateProduct.lifecycleState,
                                brandToken = dbProduct.brandToken,
                                productToken = dbProduct.token,
                                validationResult = postUpdateValidationResult,
                            ),
                        )
                        postUpdateValidationResult.throwIfErrors()

                        CreateTransactionResult(
                            product = wireResult.message,
                            wireResult = wireResult,
                            wasCreated = maybeCreated,
                            searchIndexData = buildSearchIndexSupplementalData(session, dbProduct),
                        )
                    }
                }
                var createdProduct = createResult.product
                val productWasCreated = createResult.wasCreated

                createdProduct = traceProductManagerPhase(
                    Operation.CREATE,
                    Phase.POST_TRANSACTION_WORK,
                ) {
                    val createdProductWithPredictedTaxonomy = predictTaxonomyType(createdProduct, source, productWasCreated)

                    if (productWasCreated) {
                        val productToken = createdProductWithPredictedTaxonomy.token!!

                        if (createdProductWithPredictedTaxonomy.hasMixedShipDates == true) {
                            eventRecorder.recordEndpoint(
                                sessionData = sessionDataProvider.get(),
                                path = "/create-mixed-shipping-product/$brandToken/$productToken",
                            )
                        }
                    }

                    createdProductWithPredictedTaxonomy
                }

                ProductCreateResult(
                    product = createdProduct,
                    wireResult = createResult.wireResult,
                    wasCreated = productWasCreated,
                    searchIndexData = createResult.searchIndexData,
                )
            }
        }
    }

    private fun findReplayedCreateOrNull(brandToken: Token<BRAND>, idempotenceToken: String?): ProductCreateResult? {
        if (idempotenceToken == null) {
            return null
        }
        return transactor.callPrimaryReadOnly { session ->
            val existingProduct = findExistingProductByIdempotenceTokenOrNull(session, brandToken, idempotenceToken)
                ?: return@callPrimaryReadOnly null
            val wireResult = wireAdapter.toWireResult(existingProduct)
            ProductCreateResult(
                product = wireResult.message,
                wireResult = wireResult,
                wasCreated = false,
                searchIndexData = buildSearchIndexSupplementalData(session, existingProduct),
            )
        }
    }

    private fun findExistingProductByIdempotenceTokenOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        idempotenceToken: String,
    ): DbCatalogProduct? {
        val existingProduct = productFetcher.findByIdempotenceTokenOrNull(session, brandToken, idempotenceToken)
            ?: return null
        if (existingProduct.states.isDeleted) {
            throw badRequest("A deleted product with idempotence_token $idempotenceToken already exists")
        }
        logger.warn("Not creating a duplicate of ${existingProduct.token} - returning the one we have")
        return existingProduct
    }

    @Trace
    fun updateProduct(
        product: BrandProductUpdate,
        source: ProductCreationSource? = null,
        pricesStrategy: DataUpdateStrategy = MERGE,
        taxonomyTypeSourceStatus: Status? = null,
    ): Product = updateProductWithResult(product, source, pricesStrategy, taxonomyTypeSourceStatus).product

    @Trace
    fun updateProductWithResult(
        product: BrandProductUpdate,
        source: ProductCreationSource? = null,
        pricesStrategy: DataUpdateStrategy = MERGE,
        taxonomyTypeSourceStatus: Status? = null,
    ): ProductUpdateResult {
        check(!transactor.inTransaction())

        return traceProductManagerPhase(Operation.UPDATE, Phase.TOTAL) {
            val combinedWrapper = combineWrappers<ProductUpdateResult>(
                { metricsClient.simpleTrackExecutionTimeV2("updateProduct", task = it) },
                { productChangeSourceContext.withChangeSource(source, block = it) },
            )

            combinedWrapper {
                val productToken = requireNotNull(product.token?.toValidatedToken<PRODUCT>())

                // Step 1: Normalize image tokens — ensures images belong to this entity, not another product.
                // Must happen before validation so the validator sees the correct token set.
                val productWithResolvedImages = traceProductManagerPhase(
                    Operation.UPDATE,
                    Phase.RESOLVE_EXISTING_IMAGES,
                ) {
                    imageManipulator.resolveExistingImages(product, source?.createdByUserToken)
                }

                val validatedProduct = traceProductManagerPhase(
                    Operation.UPDATE,
                    Phase.VALIDATE_INPUT,
                ) {
                    val outcome = productValidator.validateInputProductForUpdateWithResult(
                        product = productWithResolvedImages,
                        productCreationSource = source,
                    )
                    ProductValidationRecorder.recordBestEffort(
                        operation = ProductValidationLabelScope.Operation.UPDATE,
                        validationPhase = ValidationPhase.PRE_UPDATE,
                        lifecycleState = productWithResolvedImages.lifecycleState,
                        brandToken = productWithResolvedImages.brandToken?.toTokenOrNull<BRAND>(),
                        productToken = productToken,
                        productCreationSource = source,
                        validationResult = outcome.validationResult,
                    )
                    outcome.validationResult.throwIfErrors()
                    outcome.value
                }

                // Step 2: Create/update images via the backend service. Must happen outside the transaction to RPC to backend.
                val validatedProductWithImages = validatedProduct.copy(
                    data = traceProductManagerPhase(
                        Operation.UPDATE,
                        Phase.PRE_TRANSACTION_IMAGES,
                    ) {
                        imageManipulator.createAndUpdateImagesForProductData(
                            productData = validatedProduct.data,
                            productToken = productToken,
                            productUpdateMask = validatedProduct.updateMask,
                        )
                    },
                )
                // Published prepack validation hydrates every published prepack for this product inside the product
                // write transaction. Classify the request before opening that transaction so safe patches do no
                // prepack-related work while holding write locks. Validation is only necessary for patches that can
                // change prepack invariants, such as option membership, size variations, prices, orderability windows,
                // lifecycle, testers, or customizations. Metadata-only and inventory-only patches cannot make existing
                // prepack items invalid, so skip the extra in-transaction reads for those. The classifier is
                // conservative: broad masks, unknown fields, and option creates still validate.
                val requiresPublishedPrepackValidation =
                    ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productWithResolvedImages)
                val requiresProductStateRecomputation =
                    ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productWithResolvedImages)

                val (wireResult, searchIndexData) = traceProductManagerPhase(
                    Operation.UPDATE,
                    Phase.TRANSACTION,
                ) {
                    ProductValidationRecorder.runTransactionWithPostUpdateRecording(
                        transactor = transactor,
                        operation = ProductValidationLabelScope.Operation.UPDATE,
                        productCreationSource = source,
                    ) { session, capturePostUpdateSnapshot ->
                        val dbProduct = ProductQueries.findByToken(session, validatedProductWithImages.token!!.toToken())

                        if (UnchangedLifecycleStateUpdateClassifier.onlySetsCurrentLifecycleState(
                                productUpdate = productWithResolvedImages,
                                currentLifecycleState = dbProduct.states.lifecycleState,
                            )
                        ) {
                            return@runTransactionWithPostUpdateRecording Pair(
                                wireAdapter.toWireResult(dbProduct),
                                buildSearchIndexSupplementalData(session, dbProduct),
                            )
                        }

                        val validatedProductDataForUpdate = if (
                            validatedProductWithImages.updateMask.contains(BrandProductUpdate::options)
                        ) {
                            mergeProductOptions(
                                session = session,
                                validatedProductData = validatedProductWithImages.data,
                                currentDbProduct = dbProduct,
                            )
                        } else {
                            validatedProductWithImages.data
                        }

                        applyProductUpdateInSession(
                            session = session,
                            validatedProduct = validatedProductDataForUpdate,
                            dbProduct = dbProduct,
                            pricesStrategy = pricesStrategy,
                            source = source,
                            brandToken = dbProduct.brandToken,
                            catalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(dbProduct.brandToken),
                            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
                            updateMask = validatedProductWithImages.updateMask,
                            requestedExistingOptionTokens = validatedProductWithImages.data.validatedOptions
                                .mapNotNullToSet { it.option.token?.toToken<PRODUCT_OPTION>() },
                            requiresProductStateRecomputation = requiresProductStateRecomputation,
                        )

                        // Flush inside updateProduct's ProductChangeSourceContext so Product Change History attribution
                        // is still active and final validation sees Hibernate-managed updatedAt/version state.
                        session.flush()

                        // Do final validation inside the transaction in case we need to roll back.
                        val wireResult = wireAdapter.toWireResult(dbProduct)
                        val postUpdateProduct = ProductPostUpdateValidation.toBrandProductUpdate(wireResult)
                        val postUpdateValidationResult = productValidator.validateProductPostUpdateWithResult(
                            product = postUpdateProduct,
                            productCreationSource = source,
                            validatesExpiredOrderabilityDates = requiresProductStateRecomputation,
                        )
                        capturePostUpdateSnapshot(
                            ProductValidationRecorder.PostUpdateValidationSnapshot(
                                lifecycleState = postUpdateProduct.lifecycleState,
                                brandToken = dbProduct.brandToken,
                                productToken = dbProduct.token,
                                validationResult = postUpdateValidationResult,
                            ),
                        )
                        postUpdateValidationResult.throwIfErrors()

                        val searchIndexData = buildSearchIndexSupplementalData(session, dbProduct)

                        if (!requiresPublishedPrepackValidation) {
                            return@runTransactionWithPostUpdateRecording Pair(wireResult, searchIndexData)
                        }

                        // Ensure that the product update doesn't break any published pre packs.
                        val prePacks = ProductCollectionQueries.findPublishedPrePacksByProductToken(
                            session = session,
                            productToken = dbProduct.token,
                        )
                        val prepacks = prePacks.map { wireAdapter.toWire(it) }
                        val dbProductOptionsByToken = dbProduct.getNonDeletedOptions().associateBy { it.token }
                        prepackProductCollectionValidator.validatePublishedPrepacksForProductUpdate(
                            session = session,
                            dbProduct = dbProduct,
                            dbProductOptionsByToken = dbProductOptionsByToken,
                            prepacks = prepacks,
                        )

                        Pair(wireResult, searchIndexData)
                    }
                }

                traceProductManagerPhase(Operation.UPDATE, Phase.POST_TRANSACTION_WORK) {
                    if (source != null) {
                        val inventoryTouchedOptionTokens = inventoryTouchedOptionTokens(validatedProductWithImages)
                        inventorySignalSyncOrchestrator.maybeRecomputeAfterCommit(
                            productToken = productToken,
                            touchedOptionTokens = inventoryTouchedOptionTokens,
                            changeSource = source,
                        )
                    }
                }

                ProductUpdateResult(
                    product = wireResult.message,
                    wireResult = wireResult,
                    searchIndexData = searchIndexData,
                )
            }
        }
    }

    /**
     * Extracts search-index supplemental data from a [DbCatalogProduct] already managed in the
     * current write session. Reads untranslated names, option inventory quantities via
     * [CombinedInventoryQuantityReader], and the searchability verdict via [SearchableIndexedProductCalculator].
     */
    private fun buildSearchIndexSupplementalData(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): SearchIndexSupplementalData {
        val nonDeletedOptions = dbProduct.getNonDeletedOptions()
        val combinedQuantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = nonDeletedOptions.mapTo(mutableSetOf()) { it.token },
        )
        return SearchIndexSupplementalData(
            untranslatedProductName = dbProduct.getUntranslatedName(),
            optionData = nonDeletedOptions.associate { option ->
                val combinedOptionQuantities = combinedQuantitiesByOption[option.token]
                val combinedOnHand = combinedOptionQuantities?.onHand ?: InventoryQuantity.Untracked
                val combinedAvailable = combinedOptionQuantities?.available ?: InventoryQuantity.Untracked
                option.token to SearchIndexSupplementalData.OptionData(
                    untranslatedName = option.getUntranslatedName(),
                    onHandQuantity = combinedOnHand,
                    availableQuantity = combinedAvailable,
                )
            },
            isSearchable = searchableIndexedProductCalculator.isProductSearchable(session, dbProduct),
        )
    }

    private fun <T> traceProductManagerPhase(
        operation: Operation,
        phase: Phase,
        block: () -> T,
    ): T {
        return metricTracer.traceWithExecutionTimeMetric(
            operation = "catalogs.product_manager.phase",
            metric = ProductManagerPhaseExecutionTimeMetric,
            labels = listOf(
                Labels.OPERATION withValue operation,
                Labels.PHASE withValue phase,
            ),
            resource = "ProductManager.${operation.name}.${phase.name}",
            context = mapOf(
                "catalogs.product_manager.operation" to operation.name,
                "catalogs.product_manager.phase" to phase.name,
            ),
        ) { block() }
    }

    private fun createProductOption(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        dbBrand: DbCatalogBrand,
        validatedOption: ValidatedProductOptionData,
        source: ProductCreationSource?,
        catalogLocaleKey: LocaleKey,
        validatedTariffCodes: Map<String, String?>,
    ): DbCatalogProductOption {
        val option = validatedOption.option
        if (option.idempotenceToken != null) {
            val existing = ProductQueries.findOptionByIdempotenceTokenOrNull(
                session = session,
                productToken = dbProduct.token,
                idempotenceToken = option.idempotenceToken!!,
            )
            if (existing != null) {
                if (existing.states.isDeleted) {
                    throw badRequest(
                        "A deleted variant with idempotence_token ${existing.idempotenceToken} already exists",
                    )
                }
                logger.warn(
                    "Not creating a duplicate of product option ${existing.idempotenceToken} - " +
                        "returning the one we have",
                )
                return existing
            }
        }

        val dbOption = dbProductOptionFactory.create(session, dbProduct, option).apply {
            returnabilityUpdater.updateNonReturnableReason(
                session = session,
                dbProduct = dbProduct,
                newName = null,
                newDescription = null,
                newTaxonomyType = null,
                catalogLocaleKey = catalogLocaleKey,
                validatedOptions = listOf(validatedOption),
                updateMask = FieldMaskTree.allFields(),
            )

            brandCode = option.brandCode
            globalTradeItemNumber = validatedOption.globalTradeItemNumber

            hasTesters = (option.hasTesters == true)
            if (option.availableUnits != null) {
                metricsClient.incrementCounter(
                    PRODUCT_MANAGER_AVAILABLE_UNITS_IDENTIFIER,
                    SafeMetricLabel(
                        PRODUCT_MANAGER_AVAILABLE_UNITS_CHANGE_SITE,
                        AvailableUnitsChangeSite.CREATE,
                    ),
                )
            }
            onHandProductInventoryService.resetOnHandUnitsInSession(
                session = session,
                brandToken = dbProduct.brandToken,
                productToken = dbProduct.token,
                productOptionToken = this.token,
                onHandQuantity = InventoryQuantity.fromNullableLong(option.availableUnits),
                changeSource = source,
            )
            newProductOptionFulfillmentStrategyInitializer.initialize(
                session = session,
                dbBrand = dbBrand,
                productToken = dbProduct.token,
                productOptionToken = this.token,
            )

            if (option.tariffCode != null) {
                tariffCode = productOptionTariffCodeValidator.validateTariffCode(
                    option = option,
                    currentTariffCode = null,
                    validatedTariffCodes = validatedTariffCodes,
                )
            }

            productOrderabilityCalculator.setProductOptionOrderabilityFields(
                session = session,
                protoOption = option,
                dbProduct = dbProduct,
                dbProductOption = this,
                createdWith = source?.createdWith,
                updateMask = FieldMaskTree.allFields(),
            )
        }
        if (source != null) {
            eventPublisher.publish(
                ProductOptionCreationEvent(
                    token = dbOption.token,
                    time = clock.currentDateTime(),
                    source = source,
                    brandToken = dbBrand.token,
                ),
            )
        }

        imageManipulator.linkImagesToEntity(session, dbOption, option.images)

        productOptionPriceManager.createOrUpdatePrices(session, dbOption, validatedOption.prices, MERGE)

        productLifecycleStateService.updateOptionLifecycleState(
            session = session,
            dbOption = dbOption,
            lifecycleState = option.lifecycleState ?: PUBLISHED,
        )
        if (dbOption.states.isPublished) {
            productSaleStateManager.maybeSetPublishedOptionForSale(
                session = session,
                dbOption = dbOption,
                backorderedUntilDate = option.backorderedUntilDate,
                shouldNotifyBackInStock = false,
            )
        }
        productBrandAvailabilityManager.recomputeProductOptionAvailability(
            session = session,
            dbProduct = dbProduct,
            dbProductOption = dbOption,
            backorderedUntilDate = option.backorderedUntilDate?.toDateTime(),
        )

        session.update(dbOption)
        return dbOption
    }

    private fun mergeProductOptions(
        session: WriteSession,
        validatedProductData: ValidatedProductData,
        currentDbProduct: DbCatalogProduct,
    ): ValidatedProductData {
        val mergedOptions = mergeOptions(
            session = session,
            inputOptions = validatedProductData.validatedOptions,
            currentDbOptions = currentDbProduct.getNonDeletedOptions(),
        )
        return validatedProductData.copy(validatedOptions = mergedOptions)
    }

    private fun mergeOptions(
        session: WriteSession,
        inputOptions: List<ValidatedProductOptionData>,
        currentDbOptions: List<DbCatalogProductOption>,
    ): List<ValidatedProductOptionData> {
        val inputOptionTokens = inputOptions.mapToSet { it.option.token?.toToken<PRODUCT_OPTION>() }
        val unmodifiedCurrentOptions = currentDbOptions
            .asSequence()
            .filterNot { it.token in inputOptionTokens }
            .toList()
        // Our code treats empty FieldMasks as "match everything", so we need to specify a dummy to match nothing.
        val fieldMaskForUnmodifiedOptions = FieldMask(paths = listOf("nonExistentField"))

        // WARNING: This WireAdapter will translate the "unmodified" options to whatever the locale of the request is.
        // This might be fine as long as we do not write the translated options back to the database.
        val productOptions = wireAdapter.toWire(unmodifiedCurrentOptions).associateBy { it.token }
        val unmodifiedValidatedCurrentOptions = unmodifiedCurrentOptions.map { dbProductOption ->
            productOptions.getValue(dbProductOption.token.id)
                // TODO: our db contains invalid data for tariff codes and the patching behavior is odd
                .copy(tariffCode = null, predictedTariffCode = null)
                .toBrandProductOptionUpdate(updateMask = fieldMaskForUnmodifiedOptions)
        }
            .map { ProductLifecycleStateSanitizer.sanitizeInputOptionState(it).asValidatedOptionData() }

        return inputOptions + unmodifiedValidatedCurrentOptions
    }

    private fun createCustomization(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        customization: ProductCustomization,
        localeKey: LocaleKey,
    ): DbCatalogProductCustomization {
        brandProductPriceValidator.validateCustomizationCharges(customization)

        return dbProductCustomizationFactory.create(
            session = session,
            dbProduct = dbProduct,
            productCustomization = customization,
            localeKey = localeKey,
        )
    }

    private fun updateCustomization(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        customization: ProductCustomization,
        localeKey: LocaleKey,
    ): DbCatalogProductCustomization {
        if (customization.additionalCharges.isNotEmpty()) {
            brandProductPriceValidator.validateCustomizationCharges(customization)
        }

        val dbProductCustomization = dbProduct.getCustomizationsIncludingInactive()
            .firstOrNull { it.token.id == customization.token }
            ?: throw badRequest("Invalid product customization token")

        productCustomizationService.update(
            session = session,
            dbProductCustomization = dbProductCustomization,
            productCustomization = customization,
            localeKey = localeKey,
            replaceAllowedValues = true,
            updateAcceptedFileTypes = true,
        )

        session.update(dbProductCustomization)
        return dbProductCustomization
    }

    private fun upsertTesterPrices(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        testerPrices: List<ProductTesterPrice>,
    ) {
        if (testerPrices.isNotEmpty()) {
            productTesterPriceManager.createOrUpdateTesterPricesWithReplace(session, dbProduct, testerPrices)
        } else {
            dbProduct.testerPrices.filter { !it.deleted }.forEach { it.deleted = true }
        }
    }

    private fun predictTaxonomyType(
        createdProduct: Product,
        source: ProductCreationSource,
        productWasCreated: Boolean,
    ): Product {
        val productToken = createdProduct.token!!
        val isEligibleForPrediction = taxonomyPredictionEligibilityChecker.eligibleForNewProductPrediction(
            hasTaxonomyType = createdProduct.taxonomyType != null,
            productCreationSource = source,
        )

        if (!isEligibleForPrediction) {
            return createdProduct
        }

        if (source.createdWith == EXTERNAL_API_V2) {
            val brandToken = createdProduct.brandToken!!.toToken<BRAND>()
            if (settings.get(brandToken, ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126)) {
                jobPublisher.publish(
                    ExternalApiProductTaxonomyTypePredictionJob(
                        productToken = productToken.toToken(),
                        brandToken = brandToken,
                        source = source,
                    ),
                )
            }
            return createdProduct
        }

        val shouldPredictAsync = source.createdWith !in SYNCHRONOUS_PREDICTION_CREATED_WITH
        if (shouldPredictAsync) {
            jobPublisher.publish(
                ProductTaxonomyTypePredictionJob(productToken = productToken.toToken(), source = source),
            )
        } else if (productWasCreated && createdProduct.taxonomyType == null) {
            val result = productTaxonomyTypeUpdater.applyPredictedTaxonomyType(
                product = createdProduct.toTaxonomyTypePredictionProduct(),
                productCreationSource = source,
            )

            if (result.wasApplied) {
                return createdProduct.copy(taxonomyType = result.taxonomyType)
            }
        }

        return createdProduct
    }

    private fun Product.toTaxonomyTypePredictionProduct(): TaxonomyTypePredictionProduct {
        return TaxonomyTypePredictionProduct(
            token = token!!.toToken(),
            name = machineTranslatedEnglishName ?: name,
            description = machineTranslatedEnglishDescription ?: description,
            taxonomyType = taxonomyType,
            brandToken = brandToken!!.toToken(),
            hasUserDefinedTaxonomyType = taxonomyType != null,
            imageUrl = catalogProductImageSelector.selectProductImage(this)?.url,
        )
    }

    private fun inventoryTouchedOptionTokens(
        validatedProductWithImages: ValidatedProductUpdate,
    ): Set<Token<PRODUCT_OPTION>> {
        if (!validatedProductWithImages.updateMask.contains(BrandProductUpdate::options)) {
            return setOf()
        }
        return extractInventoryTouchedOptionTokens(validatedProductWithImages.data.validatedOptions)
    }
}

/**
 * Combines multiple function wrappers into a single wrapper that applies all of them in sequence.
 *
 * This is useful to reduce the block nesting when applying multiple cross-cutting concerns such as
 * metrics tracking and context propagation. The wrappers are applied from right to left.
 *
 * Example:
 * ```
 * val combined = combineWrappers<Product>(
 *     { metricsClient.simpleTrackExecutionTimeV2("createProduct", task = it) },
 *     { productChangeSourceContext.withChangeSource(source, block = it) },
 * )
 * return combined { /* business logic */ }
 * ```
 *
 * This is equivalent to the more nested:
 * ```
 * return metricsClient.simpleTrackExecutionTimeV2("createProduct") {
 *     productChangeSourceContext.withChangeSource(source) {
 *         /* business logic */
 *     }
 * }
 * ```
 */
private fun <T> combineWrappers(vararg wrappers: ((() -> T) -> T)): ((() -> T) -> T) {
    return wrappers.foldRight({ block -> block() }) { wrapper, acc ->
        {
                block ->
            wrapper { acc(block) }
        }
    }
}

/**
 * Returns tokens of options whose per-option update mask covers an inventory-signal input
 * (`availableUnits` or `backorderedUntilDate`). An empty mask also counts: `FieldMaskTree`
 * treats it as "all fields" and `updateExistingOptions` applies the proto's inventory fields
 * unconditionally. Options with no token are skipped.
 */
private fun extractInventoryTouchedOptionTokens(
    validatedOptions: List<ValidatedProductOptionData>,
): Set<Token<PRODUCT_OPTION>> = validatedOptions
    .asSequence()
    .filter { validated ->
        val mask = validated.updateMask
        mask.isEmpty() ||
            mask.contains(BrandProductOptionUpdate::availableUnits) ||
            mask.contains(BrandProductOptionUpdate::backorderedUntilDate)
    }
    .mapNotNullToSet { it.option.token?.toToken<PRODUCT_OPTION>() }
