package com.faire.catalogs.products

import com.faire.api.DataUpdateStrategy
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.external.service.BatchOperationStateChanger
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob.ValidatedProductUpdate
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeUpdateService
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier.GeoRestrictionsWriteFailure
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.UrlFactory
import com.faire.common.runIf
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.BrandProductTag
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.google.protobuf.faire.isEmpty
import com.google.protobuf.faire.isNotEmpty
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handler for updating a product and its options in a batch operation.
 */
@Singleton
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val failureClassifier: ProductBatchUpdateFailureClassifier,
    urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val batchOperationStateChanger: BatchOperationStateChanger,
    private val owningBrandCache: OwningBrandCache,
    private val productWriteService: ProductWriteService,
    private val inventoryServiceClient: InventoryServiceClient,
    private val inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
    private val brandProductTagManager: BrandProductTagManager,
    private val productVariationAttributeEditor: ProductVariationAttributeEditor,
    private val productOptionFulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
    private val productLeadTimeUpdateService: ProductLeadTimeUpdateService,
    private val productGeoRestrictionsService: ProductGeoRestrictionsService,
) : JobHandler<ProductBatchUpdateItemJob> {
    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(ProductBatchUpdateItemJobHandler::class)
    }
    private val urlFactory by lazy { urlFactoryBuilderProvider.get().build(viewOnTheWeb = true) }

    override fun handle(job: ProductBatchUpdateItemJob): JobRun {
        return try {
            patchProduct(job.batchOperationToken, job.validatedProductUpdate, job.productCreationSource)

            transactor.callPrimary { session ->
                val productToken = job.validatedProductUpdate.token
                batchOperationStateChanger.completeBatchOperation(
                    session = session,
                    batchOperationToken = job.batchOperationToken,
                    productToken = productToken,
                    url = urlFactory.productPage(productToken = productToken),
                )
            }

            JobRun.done()
        } catch (ex: Exception) {
            val jobRunResult = failureClassifier.classify(job.validatedProductUpdate.token, ex)
            if (jobRunResult.final) {
                failBatchOperation(job, jobRunResult.message!!)
            }
            jobRunResult
        }
    }

    override fun onDeadLettered(
        job: ProductBatchUpdateItemJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        failBatchOperation(job, jobRun.message ?: failureClassifier.failureMessage(job.validatedProductUpdate.token))
        return defaultMetricTags
    }

    private fun failBatchOperation(job: ProductBatchUpdateItemJob, errorMessage: String) {
        // an exception can cause the transaction to roll back, so failure is marked separately
        transactor.callPrimary { session ->
            batchOperationStateChanger.failBatchOperation(
                session = session,
                batchOperationToken = job.batchOperationToken,
                productToken = job.validatedProductUpdate.token,
                errorMessage = errorMessage,
            )
        }
    }

    private fun patchProduct(
        batchOperationToken: Token<BATCH_OPERATION>,
        validatedProductUpdate: ValidatedProductUpdate,
        productCreationSource: ProductCreationSource?,
    ) {
        val update = buildUpdateProduct(patchProductUpdate = validatedProductUpdate)
        val productToken = validatedProductUpdate.token
        val brandToken = owningBrandCache.getOwningBrand(productToken)

        if (update.brandProductUpdate.updateMask!!.isNotEmpty()) {
            productWriteService.updateProduct(
                product = update.brandProductUpdate,
                source = productCreationSource,
                pricesStrategy = DataUpdateStrategy.REPLACE,
                taxonomyTypeSourceStatus = ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND,
            )
        }

        // Update inventory units
        if (update.onHandQuantitiesByProductOptionTokens.isNotEmpty()) {
            inventoryServiceClient.resetInventoryUnits(
                idempotenceToken = inventoryIdempotenceTokenComputer.computeIdempotenceToken(
                    operation = "batch-update|${batchOperationToken.id}",
                    productToken = productToken,
                ),
                productToken = productToken,
                quantities = update.onHandQuantitiesByProductOptionTokens.map { (optionToken, onHandQuantity) ->
                    InventoryServiceClient.OptionQuantity(
                        productOptionToken = optionToken,
                        onHandQuantity = onHandQuantity,
                        committedQuantity = null,
                    )
                },
                changeSource = productCreationSource,
            )
        }

        if (validatedProductUpdate.patchProductTags) {
            brandProductTagManager.setBrandProductTags(
                productToken = productToken,
                brandToken = brandToken,
                tagNames = update.brandProductTags.map { it.name!! },
            )
        }

        if (validatedProductUpdate.patchVariationAttributeValues) {
            transactor.callPrimary { session ->
                productVariationAttributeEditor.updateProductVariationAttributes(
                    session = session,
                    productToken = productToken,
                    requestedAttributeValues = update.variationAttributeValues,
                    expectedOptimisticLockVersion = null,
                )
            }
        }

        val fulfillmentPreferencesUpdates = validatedProductUpdate.options.mapNotNull { optionUpdate ->
            if (!optionUpdate.patchFulfillmentBarcodes) {
                return@mapNotNull null
            }

            FulfillmentPreferencesUpdate(
                productOptionToken = optionUpdate.token.id,
                fulfillmentBarcodes = optionUpdate.fulfillmentBarcodes,
                updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                    .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                    .build(),
            )
        }

        if (fulfillmentPreferencesUpdates.isNotEmpty()) {
            productOptionFulfillmentPreferencesService.updateFulfillmentPreferences(
                brandToken = brandToken,
                updates = fulfillmentPreferencesUpdates,
            )
        }

        if (validatedProductUpdate.patchLeadTimeConfig) {
            productLeadTimeUpdateService.updateProductLeadTime(
                productToken = productToken,
                leadTimeConfig = validatedProductUpdate.leadTimeConfig,
            )
        }

        if (validatedProductUpdate.patchGeoRestrictions) {
            // The diff-based write keeps a retry after a partial save from republishing committed geo changes.
            try {
                productGeoRestrictionsService.updateGeoRestrictions(
                    productToken = productToken,
                    brandToken = brandToken,
                    geoRestrictions = validatedProductUpdate.geoRestrictions,
                )
            } catch (ex: Exception) {
                throw GeoRestrictionsWriteFailure(ex)
            }
        }
    }

    private fun buildUpdateProduct(
        patchProductUpdate: ValidatedProductUpdate,
    ): BatchBrandProductUpdateItem {
        val onHandQuantitiesByProductOptionTokens = mutableMapOf<Token<PRODUCT_OPTION>, InventoryQuantity>()

        val brandProductUpdate = computePatchBasedBrandProductUpdate(
            patchProductUpdate = patchProductUpdate,
            onPatchOnHandUnitsRequested = { optionToken, quantity ->
                onHandQuantitiesByProductOptionTokens[optionToken] = quantity
            },
        )

        // We only patch if [patchVariationAttributeValues] is true, so we can use an `orEmpty()` rather than fetching.
        val variationAttributeValues = patchProductUpdate.variationAttributeValues
            .takeIf {
                patchProductUpdate.patchVariationAttributeValues &&
                    patchProductUpdate.variationAttributeValues != null
            }
            .orEmpty()

        // We only patch if [patchProductTags] is true, so we can use an `orEmpty()` rather than fetching.
        val brandProductTags = patchProductUpdate.productTags
            .takeIf { patchProductUpdate.patchProductTags }
            .orEmpty()

        return BatchBrandProductUpdateItem(
            brandProductUpdate = brandProductUpdate,
            variationAttributeValues = variationAttributeValues,
            onHandQuantitiesByProductOptionTokens = onHandQuantitiesByProductOptionTokens,
            brandProductTags = brandProductTags,
        )
    }

    private fun computePatchBasedBrandProductUpdate(
        patchProductUpdate: ValidatedProductUpdate,
        onPatchOnHandUnitsRequested: (Token<PRODUCT_OPTION>, InventoryQuantity) -> Unit,
    ): BrandProductUpdate {
        val brandToken = owningBrandCache.getOwningBrand(patchProductUpdate.token)
        val productBuilder = MessageWithUpdateMaskBuilder(
            baseMessage = BrandProductUpdate(
                token = patchProductUpdate.token.id,
                brandToken = brandToken.id,
            ),
        )
            .runIf(patchProductUpdate.patchDescription) {
                addProperty(BrandProductUpdate::description).withValue(patchProductUpdate.description)
            }
            .runIf(patchProductUpdate.patchMadeInCountry) {
                addProperty(BrandProductUpdate::madeInCountry).withValue(patchProductUpdate.madeInCountry.orEmpty())
            }
            .runIf(patchProductUpdate.patchTaxonomyTypeToken) {
                addProperty(BrandProductUpdate::taxonomyType)
                    .withValue(TaxonomyType(token = patchProductUpdate.taxonomyTypeToken))
            }
            .runIf(patchProductUpdate.patchMakerBestSeller) {
                addProperty(BrandProductUpdate::makerBestSeller).withValue(patchProductUpdate.makerBestSeller)
            }
            .runIf(patchProductUpdate.patchUnitMultiplier) {
                addProperty(BrandProductUpdate::unitMultiplier).withValue(patchProductUpdate.unitMultiplier)
            }
            .runIf(patchProductUpdate.patchAllowSalesWhenOutOfStock) {
                addProperty(BrandProductUpdate::allowSalesWhenOutOfStock)
                    .withValue(patchProductUpdate.allowSalesWhenOutOfStock)
            }
            .runIf(patchProductUpdate.patchName) {
                addProperty(BrandProductUpdate::name).withValue(patchProductUpdate.name)
            }
            .runIf(patchProductUpdate.patchPreorderable) {
                addProperty(BrandProductUpdate::preorderable).withValue(patchProductUpdate.preorderable)
            }
            .runIf(patchProductUpdate.patchExpectedShipDate) {
                addProperty(BrandProductUpdate::expectedShipDate).withValue(patchProductUpdate.expectedShipDate)
            }
            .runIf(patchProductUpdate.patchExpectedShipWindowDays) {
                addProperty(BrandProductUpdate::expectedShipWindowDays)
                    .withValue(patchProductUpdate.expectedShipWindowDays)
            }
            .runIf(patchProductUpdate.patchOrderByDate) {
                addProperty(BrandProductUpdate::orderByDate).withValue(patchProductUpdate.orderByDate)
            }
            .runIf(
                patchProductUpdate.patchCustomizations &&
                    patchProductUpdate.customizationsV2 == null &&
                    patchProductUpdate.customizations.isNotEmpty(),
            ) {
                addProperty(BrandProductUpdate::customizations).withValue(patchProductUpdate.customizations)
            }
            .runIf(patchProductUpdate.patchCustomizations && patchProductUpdate.customizationsV2 != null) {
                addProperty(BrandProductUpdate::customizations).withValue(patchProductUpdate.customizations)
                    .addProperty(BrandProductUpdate::customizationsV2).withValue(patchProductUpdate.customizationsV2)
            }
            .runIf(patchProductUpdate.patchProductInformation) {
                addProperty(BrandProductUpdate::productInformation)
                    .withValue(patchProductUpdate.productInformation.orEmpty())
            }
            .runIf(patchProductUpdate.patchAttributeValues) {
                addProperty(BrandProductUpdate::attributeValues).withValue(patchProductUpdate.attributeValues)
            }
            .runIf(patchProductUpdate.patchImages && patchProductUpdate.images.isNotEmpty()) {
                addProperty(BrandProductUpdate::images).withValue(patchProductUpdate.images)
            }
            .runIf(
                // by construction, we only allow either patchPerStyleMinOrderQuantity or patchMinOrderQuantity
                patchProductUpdate.patchMinOrderQuantity,
            ) {
                addProperty(BrandProductUpdate::minOrderQuantity).withValue(patchProductUpdate.minOrderQuantity)
                addProperty(BrandProductUpdate::perStyleMinOrderQuantity).withValue(0L)
            }
            .runIf(
                // by construction, we only allow either patchPerStyleMinOrderQuantity or patchMinOrderQuantity
                patchProductUpdate.patchPerStyleMinOrderQuantity,
            ) {
                addProperty(BrandProductUpdate::perStyleMinOrderQuantity)
                    .withValue(patchProductUpdate.perStyleMinOrderQuantity)
                addProperty(BrandProductUpdate::minOrderQuantity).withValue(0L)
                addProperty(BrandProductUpdate::unitMultiplier).withValue(1L)
            }

        val updateProductOptions = patchProductUpdate.options.mapNotNull { patchOption ->
            if (patchOption.patchOnHandUnits) {
                onPatchOnHandUnitsRequested(
                    patchOption.token,
                    InventoryQuantity.fromNullableLong(patchOption.onHandUnits),
                )
            }

            buildProductOptionUpdateIfPatchedOrNull(patchOption)
        }

        val (updateProduct, productUpdateMask) = productBuilder
            // For preorderable, we need to update the preorderability of all options
            .runIf(updateProductOptions.isNotEmpty()) {
                productBuilder.addProperty(BrandProductUpdate::options).withValue(updateProductOptions)
            }
            .build()

        return updateProduct.copy(
            updateMask = productUpdateMask,
            options = updateProductOptions,
        )
    }

    private fun buildProductOptionUpdateIfPatchedOrNull(
        patchOption: ProductBatchUpdateItemJob.ValidatedProductOptionUpdate,
    ): BrandProductOptionUpdate? {
        val optionBuilder = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate(token = patchOption.token.id))
            .runIf(patchOption.patchMeasurements) {
                addProperty(BrandProductOptionUpdate::measurements).withValue(patchOption.measurements)
            }
            .runIf(patchOption.patchCaseMeasurements) {
                addProperty(BrandProductOptionUpdate::caseMeasurements).withValue(patchOption.caseMeasurements)
            }
            .runIf(patchOption.patchPrices && patchOption.prices != null) {
                addProperty(BrandProductOptionUpdate::prices).withValue(patchOption.prices.orEmpty())
            }
            .runIf(patchOption.patchBrandCode) {
                addProperty(BrandProductOptionUpdate::brandCode).withValue(patchOption.brandCode)
            }
            .runIf(patchOption.patchGtin) {
                addProperty(BrandProductOptionUpdate::gtin).withValue(patchOption.gtin)
            }
            .runIf(patchOption.patchTariffCode) {
                addProperty(BrandProductOptionUpdate::tariffCode).withValue(patchOption.tariffCode.orEmpty())
            }
            .runIf(patchOption.patchOrderabilityType) {
                addProperty(BrandProductOptionUpdate::orderabilityType).withValue(patchOption.orderabilityType)
            }
            .runIf(patchOption.patchExpectedShipDate) {
                addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(patchOption.expectedShipDate)
            }
            .runIf(patchOption.patchExpectedShipWindowDays) {
                addProperty(BrandProductOptionUpdate::expectedShipWindowDays)
                    .withValue(patchOption.expectedShipWindowDays)
            }
            .runIf(patchOption.patchStopSellingAt) {
                addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(patchOption.stopSellingAt)
            }
            .runIf(patchOption.patchBackorderedUntilDate) {
                addProperty(BrandProductOptionUpdate::backorderedUntilDate).withValue(patchOption.backorderedUntilDate)
            }
            .runIf(patchOption.patchImages) {
                addProperty(BrandProductOptionUpdate::images).withValue(patchOption.images)
            }
            .runIf(patchOption.patchOnHandUnits) {
                addProperty(BrandProductOptionUpdate::availableUnits).withValue(patchOption.onHandUnits)
            }

        val (optionUpdate, optionUpdateMask) = optionBuilder.build()

        // If we have no updates, don't keep the update
        return optionUpdate.copy(updateMask = optionUpdateMask).takeUnless { optionUpdateMask.isEmpty() }
    }

    private class BatchBrandProductUpdateItem(
        val brandProductUpdate: BrandProductUpdate,
        val variationAttributeValues: List<ProductVariationMapTaxonomyAttributes>,
        val onHandQuantitiesByProductOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        val brandProductTags: List<BrandProductTag>,
    )
}
