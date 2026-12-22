package com.faire.shop_integration.converters

import com.faire.address.Country
import com.faire.address.toGeoConstraint
import com.faire.common.HtmlCleaner
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.product.GeoSpecificPricing
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRulesService
import com.faire.shop_integration.faire.brand.catalog.import_rules.ResolvedImportRules
import com.faire.shop_integration.faire.brand.catalog.isPosImageEligibleForShopifyImport
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.MatchedPosProductOptionToProductOptionToken
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher.ImageMatchContext
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher.PosImageData
import com.faire.shop_integration.faire.brand.sync.inventory.ShopifyInventoryUnitsResolver
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionFields
import com.faire.shop_integration.link.brand.preorder_sync.ShopifyPreorderCreateFieldsService
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariationOrdering
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.lang.IllegalStateException
import java.time.Instant
import kotlin.collections.map

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class ShopifyToFaireProductConverter @Inject internal constructor(
    private val shopifyToFaireProductPriceConverter: ShopifyToFaireProductPriceConverter,
    private val geoSpecificPricing: GeoSpecificPricing,
    private val shopifyProductCaseSizeResolver: ShopifyProductCaseSizeResolver,
    private val shopifyInventoryUnitsResolver: ShopifyInventoryUnitsResolver,
    private val settings: Settings,
    private val importRulesService: ImportRulesService,
    private val shopifyPreorderCreateFieldsService: ShopifyPreorderCreateFieldsService,
) {
    fun toFaireCreateInternalProduct(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        dbPosProductOptionIds: Collection<Id<DbPosProductOption>>,
        productCreationLifecycleState: ProductCreationLifecycleState,
        idempotencePrefix: String,
        imagePushResult: ImagePushResult,
        dbPriceConversionSetting: DbPriceConversionSetting,
        caseSize: Long?,
        minOrderQuantity: Long?,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    ): ConversionResult {
        if (dbPosProduct.pos_link.posType != RetailerPosType.SHOPIFY) {
            return ConversionResult.Failure("Cannot convert non-Shopify product", dbPosProductOptionIds.size)
        }
        val productLifecycleState = when (productCreationLifecycleState) {
            ProductCreationLifecycleState.PUBLISHED -> LifecycleState.PUBLISHED
            ProductCreationLifecycleState.PRODUCT_CREATION_LIFECYCLE_STATE_UNKNOWN,
            ProductCreationLifecycleState.DRAFT,
            -> LifecycleState.DRAFT
        }

        val posOptionsToCreate = dbPosProduct
            .options
            .filter { it.id in dbPosProductOptionIds && !it.deleted }
        if (posOptionsToCreate.isEmpty()) {
            return if (dbPosProduct.deleted) {
                // The product could have been deleted in the time since we fetched POS product IDs to import in
                // [BrandCatalogImportService] in which case we can skip trying to convert the product.
                ConversionResult.Skip("Shopify product is already deleted")
            } else {
                ConversionResult.Failure("Shopify product has no options and is not deleted", dbPosProductOptionIds.size)
            }
        }

        // Assume we persisted things correctly
        val variationMapAndNamesMap = computeVariationMapAndNames(
            session = session,
            variationOrderings = dbPosProduct.variation_orderings,
            options = posOptionsToCreate,
        )
        val variationMap = variationMapAndNamesMap.variationMap
        val variationNamesMap = variationMapAndNamesMap.variationNamesMap

        // sanity check for the default option:
        if (variationMap.entries.isEmpty() && posOptionsToCreate.size > 1) {
            return ConversionResult.Failure("Shopify product has multiple default options", dbPosProductOptionIds.size)
        }

        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, dbPosProduct.pos_link.id)
        val resolvedImportRules = resolveImportRules(session, dbBrandLink, dbPosProduct)
        val effectiveCaseSize = resolvedImportRules?.casePackSize ?: caseSize
        val defaultMinOrderQuantity = minOrderQuantity.takeIf {
            dbBrandLink != null && settings.get(dbBrandLink.faire_brand.token, ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116)
        }

        val startingAvailableUnitsByExternalId = dbBrandLink
            ?.let { activeBrandLink ->
                shopifyInventoryUnitsResolver.resolveStartingAvailableUnitsByExternalId(
                    session = session,
                    dbBrandLink = activeBrandLink,
                    dbPosProductOptions = posOptionsToCreate,
                    faireProductUnitMultiplier = effectiveCaseSize,
                )
            }
            .orEmpty()

        val preorderOptionsToCreate = dbBrandLink?.let { activeBrandLink ->
            shopifyPreorderCreateFieldsService.resolve(
                session = session,
                dbBrandLink = activeBrandLink,
                dbPosProduct = dbPosProduct,
                posProductOptionIdsToCreate = posOptionsToCreate.map { dbPosOption -> dbPosOption.id },
            )
        }

        val externalIdToOptionsMap = posOptionsToCreate.associate { dbPosOption ->
            val internalProductOption = toFaireCreateInternalProductOption(
                session = session,
                dbPosProductOption = dbPosOption,
                dbBrandLink = dbBrandLink,
                faireProductUnitMultiplier = effectiveCaseSize,
                idempotencePrefix = idempotencePrefix,
                imagePushResult = imagePushResult,
                dbPriceConversionSetting = dbPriceConversionSetting,
                variationNamesMap = variationNamesMap,
                isDefault = variationMap.entries.isEmpty(),
                lifecycleState = LifecycleState.PUBLISHED,
                availableUnits = startingAvailableUnitsByExternalId[dbPosOption.external_id],
                preorderFields = preorderOptionsToCreate?.optionFieldsFor(dbPosOption.id),
            )
            dbPosOption.external_id to internalProductOption
        }

        val outOfStockPolicyResolution = resolveOutOfStockPolicy(
            session = session,
            dbBrandLink = dbBrandLink,
            dbPosProduct = dbPosProduct,
            posOptionsToCreate = posOptionsToCreate,
        )

        val createdProductLifecycleState = if (preorderOptionsToCreate?.createAsDraft == true) {
            LifecycleState.DRAFT
        } else {
            productLifecycleState
        }

        return ConversionResult.Success(
            product = CreateInternalProduct(
                idempotenceToken = idempotencePrefix + "_" + dbPosProduct.external_id, // external ids are unique
                variationMap = variationMap,
                options = externalIdToOptionsMap.values.toList(),
                name = formatProductName(dbPosProduct.name),
                imageTokens = dbPosProduct.imagesV2.mapNotNull { dbPosImage ->
                    dbPosImage.externalId?.let { imagePushResult.imageExternalIdToToken[it]?.id }
                },
                lifecycleState = createdProductLifecycleState,
                unitMultiplier = effectiveCaseSize,
                minOrderQuantity = resolveMinOrderQuantity(
                    resolvedImportRules?.minOrderQuantity ?: defaultMinOrderQuantity,
                    effectiveCaseSize,
                ),
                description = formatProductDescription(dbPosProduct.description),
                taxonomyTypeToken = taxonomyTypeToken?.id,
                externalTaxonomyType = dbPosProduct.pos_product_category?.name,
                madeInCountry = dbBrandLink
                    ?.let { madeInCountrySharedByOptions(session, dbPosProduct, posOptionsToCreate) }
                    ?.iso3166alpha3,
                allowSalesWhenOutOfStock = outOfStockPolicyResolution?.allowSalesWhenOutOfStock,
            ),
            faireIdempotenceTokenToShopifyIdMap = externalIdToOptionsMap.map { it.value.idempotenceToken!! to it.key }
                .toMap(),
            posProductUpdatedAt = dbPosProduct.external_updated_at,
            outOfStockPolicyResolution = outOfStockPolicyResolution,
            preorderPosProductOptionIds = preorderOptionsToCreate?.preorderPosProductOptionIds,
            appliedPreorderPosProductOptionIds = preorderOptionsToCreate?.appliedPosProductOptionIds.orEmpty(),
        )
    }

    private fun resolveImportRules(
        session: ReadSession,
        dbBrandLink: DbBrandLink?,
        dbPosProduct: DbPosProduct,
    ): ResolvedImportRules? {
        if (dbBrandLink == null ||
            !settings.get(dbBrandLink.faire_brand.token, ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109)
        ) {
            return null
        }
        return importRulesService.resolveActive(
            session = session,
            dbBrandLink = dbBrandLink,
            dbPosProduct = dbPosProduct,
        )
    }

    private fun resolveMinOrderQuantity(minOrderQuantity: Long?, caseSize: Long?): Long? {
        if (minOrderQuantity == null || caseSize == null) {
            return caseSize
        }
        return roundUpToMultipleOf(minOrderQuantity, caseSize)
    }

    private fun roundUpToMultipleOf(quantity: Long, caseSize: Long): Long {
        if (caseSize <= 1) {
            return quantity
        }
        return (quantity + caseSize - 1) / caseSize * caseSize
    }

    private fun resolveOutOfStockPolicy(
        session: ReadSession,
        dbBrandLink: DbBrandLink?,
        dbPosProduct: DbPosProduct,
        posOptionsToCreate: List<DbPosProductOption>,
    ): OutOfStockPolicyResolution? {
        if (dbBrandLink == null) {
            return null
        }
        if (!dbBrandLink.outOfStockPolicySync ||
            !settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)
        ) {
            return null
        }
        return OutOfStockPolicyResolution(
            brandToken = dbBrandLink.faire_brand.token,
            productIdentifier = "pos product ${dbPosProduct.id} (external id ${dbPosProduct.external_id})",
            optionSellsWhenOutOfStock = posOptionsToCreate.map { it.sellsWhenOutOfStock },
        )
    }

    /**
     * Converts a Shopify product to a Faire brand product update for content sync.
     * Note that this currently only includes attributes used for content sync. To sync more attributes we should
     * include them in the response here.
     */
    fun toFaireBrandProductUpdateForContentSync(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        faireProductToken: Token<PRODUCT>,
        faireBrandToken: Token<BRAND>,
        matchedPosProductOptionsData: List<MatchedPosProductOptionToProductOptionToken>,
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements>,
    ): BrandProductUpdate {
        return toFaireBrandProductUpdateForContentSyncWithGtinValidation(
            session = session,
            dbPosProduct = dbPosProduct,
            faireProductToken = faireProductToken,
            faireBrandToken = faireBrandToken,
            matchedPosProductOptionsData = matchedPosProductOptionsData,
            existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
        ).productUpdate
    }

    internal fun toFaireBrandProductUpdateForContentSyncWithGtinValidation(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        faireProductToken: Token<PRODUCT>,
        faireBrandToken: Token<BRAND>,
        matchedPosProductOptionsData: List<MatchedPosProductOptionToProductOptionToken>,
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements>,
    ): ContentSyncProductUpdateConversion {
        val productOptionConversions = matchedPosProductOptionsData.map { optionData ->
            toBrandProductOptionUpdateForContentSync(
                matchedPosProductOptionData = optionData,
                existingFaireMeasurements = existingFaireMeasurementsByOptionToken[optionData.faireProductOptionToken],
            )
        }

        return ContentSyncProductUpdateConversion(
            productUpdate = BrandProductUpdate(
                token = faireProductToken.id,
                brandToken = faireBrandToken.id,
                name = formatProductName(dbPosProduct.name),
                description = formatProductDescription(dbPosProduct.description),
                madeInCountry = determineProductMadeInCountry(
                    session = session,
                    posProduct = dbPosProduct,
                    posProductOptions = dbPosProduct.options,
                )?.iso3166alpha3?.name,
                options = productOptionConversions.map { it.productOptionUpdate },
            ),
            invalidGtinsByProductOptionToken = productOptionConversions.mapNotNull { conversion ->
                conversion.invalidGtin?.let { conversion.productOptionToken to it }
            }.toMap(),
        )
    }

    private fun toBrandProductOptionUpdateForContentSync(
        matchedPosProductOptionData: MatchedPosProductOptionToProductOptionToken,
        existingFaireMeasurements: Measurements?,
    ): ContentSyncProductOptionUpdateConversion {
        val dbPosProductOption = matchedPosProductOptionData.dbPosProductOption
        val gtinConversion = classifyShopifyGtin(dbPosProductOption.upc)
        val isMassNonEmpty = dbPosProductOption.mass != 0.0 && dbPosProductOption.mass != null

        return ContentSyncProductOptionUpdateConversion(
            productOptionToken = matchedPosProductOptionData.faireProductOptionToken,
            productOptionUpdate = BrandProductOptionUpdate(
                token = matchedPosProductOptionData.faireProductOptionToken.id,
                brandCode = dbPosProductOption.sku,
                gtin = (gtinConversion as? ShopifyGtinConversion.Valid)?.gtin?.code,
                tariffCode = dbPosProductOption.harmonized_system_code,
                measurements = Measurements(
                    weight = dbPosProductOption.mass.takeIf { isMassNonEmpty },
                    massUnit = dbPosProductOption.mass_unit.takeIf { isMassNonEmpty },
                    distanceUnit = existingFaireMeasurements?.distanceUnit,
                    length = existingFaireMeasurements?.length,
                    width = existingFaireMeasurements?.width,
                    height = existingFaireMeasurements?.height,
                ),
            ),
            invalidGtin = gtinConversion as? ShopifyGtinConversion.Invalid,
        )
    }

    /**
     * Converts a Shopify product to a Faire brand product update for image sync.
     */
    fun toFaireBrandProductUpdateForImageSync(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        faireProductToken: Token<PRODUCT>,
        faireBrandToken: Token<BRAND>,
        shopifyToFaireImageMatcher: ShopifyToFaireImageMatcher,
        existingFaireProduct: InternalProduct,
        matchedPosProductOptionsData: List<MatchedPosProductOptionToProductOptionToken>,
    ): BrandProductUpdate {
        val filteredProductImages = filterProductLevelImagesExcludingUnmatchedOptionImages(
            session = session,
            dbPosProduct = dbPosProduct,
            matchedPosProductOptionsData = matchedPosProductOptionsData,
        )

        val productImageConversionResult = convertPosImagesToFaireImagesForImageSync(
            session = session,
            shopifyToFaireImageMatcher = shopifyToFaireImageMatcher,
            dbPosImages = filteredProductImages,
            context = ImageMatchContext.Product,
        )
        val productImages = productImageConversionResult.images

        var matchedProductOptionImages = 0
        var totalProductOptionImages = 0
        val productOptions = matchedPosProductOptionsData.map { optionData ->
            val imageConversionResult = convertPosImagesToFaireImagesForImageSync(
                session = session,
                shopifyToFaireImageMatcher = shopifyToFaireImageMatcher,
                dbPosImages = optionData.dbPosProductOption.imagesV2,
                context = ImageMatchContext.ProductOption(optionData.faireProductOptionToken),
            )
            matchedProductOptionImages += imageConversionResult.matchedImagesCount
            totalProductOptionImages += imageConversionResult.images.size

            return@map BrandProductOptionUpdate(
                token = optionData.faireProductOptionToken.id,
                images = imageConversionResult.images,
            )
        }

        logger.info(
            message = "Image match results for product $faireProductToken",
            metadata = mapOf(
                "productToken" to faireProductToken.id,
                "posProductId" to dbPosProduct.id,
                "brandToken" to faireBrandToken.id,
                "matchedProductLevelImagesCount" to productImageConversionResult.matchedImagesCount,
                "matchedProductOptionImagesCount" to matchedProductOptionImages,
                "totalPosProductLevelImages" to productImages.size,
                "totalPosOptionLevelImages" to totalProductOptionImages,
                "totalFaireProductLevelImagesBeforeSync" to existingFaireProduct.internalImages.size,
                "totalFaireOptionLevelImagesBeforeSync" to existingFaireProduct.options.sumOf { it.internalImages.size },
            ),
        )

        // Options can exist on Faire which are not linked to a Shopify option. These options can have their own images
        // which should be included in the product-level images. To ensure the images for Faire-only options are not
        // removed from the product-level images, we need to specifically include them in the update request.
        val matchedFaireOptionTokens = matchedPosProductOptionsData.mapToSet { it.faireProductOptionToken.id }
        val faireOnlyOptionImages = fetchFaireOnlyOptionImages(
            session = session,
            existingFaireProduct = existingFaireProduct,
            existingProductImageTokensToSync = productImages.mapNotNullToSet { it.token?.toToken() },
            matchedFaireOptionTokens = matchedFaireOptionTokens,
            posProductImagesSize = productImages.size,
        )
        val allProductImages = productImages + faireOnlyOptionImages

        return BrandProductUpdate(
            token = faireProductToken.id,
            brandToken = faireBrandToken.id,
            images = allProductImages,
            options = productOptions,
        )
    }

    /**
     * Filters product-level images to exclude those that belong only to options that are not matched on Faire.
     *
     * On Shopify, product option images are always also included in the product-level images. This method filters
     * out product-level images that are associated with only options that don't exist on Faire, preventing
     * orphaned option images from being imported to the product level on Faire.
     */
    private fun filterProductLevelImagesExcludingUnmatchedOptionImages(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        matchedPosProductOptionsData: List<MatchedPosProductOptionToProductOptionToken>,
    ): List<DbPosImageV2> {
        // Get all images from options that are matched on Faire
        val matchedOptionImageIds = matchedPosProductOptionsData
            .flatMap { it.dbPosProductOption.imagesV2 }
            .mapToSet { it.id }

        // Get all images from ALL options (matched and unmatched)
        val allOptionImageIds = dbPosProduct.options
            .flatMap { it.imagesV2 }
            .mapToSet { it.id }

        // Filter product-level images to include:
        // 1. Images that are not associated with any option
        // 2. Images associated with a matched option
        return dbPosProduct.imagesV2.filter { image ->
            val imageId = image.id
            imageId !in allOptionImageIds || imageId in matchedOptionImageIds
        }
    }

    private fun convertPosImagesToFaireImagesForImageSync(
        session: ReadSession,
        shopifyToFaireImageMatcher: ShopifyToFaireImageMatcher,
        dbPosImages: List<DbPosImageV2>,
        context: ImageMatchContext,
    ): ImageConversionResult {
        var matchedImageCount = 0
        val images = dbPosImages
            .asSequence()
            .filter { it.isPosImageEligibleForShopifyImport(session) }
            .mapNotNullToSet { dbPosImage ->
                val matchedFaireImage = shopifyToFaireImageMatcher.findMatchForImage(
                    posImageData = PosImageData.fromDbPosImageV2(session, dbPosImage),
                    context = context,
                )
                if (matchedFaireImage != null) {
                    matchedImageCount++
                }
                val imageType = when (context) {
                    is ImageMatchContext.Product -> Image.Type.PRODUCT
                    is ImageMatchContext.ProductOption -> Image.Type.PRODUCT_OPTION
                }
                Image(
                    token = matchedFaireImage?.token,
                    url = matchedFaireImage?.url ?: dbPosImage.externalUrl,
                    type = imageType,
                    tags = matchedFaireImage?.tags ?: listOf(),
                )
            }
            .mapIndexed { sequence, image ->
                // Set sequence numbers after deduplication
                image.copy(sequence = sequence.toLong())
            }
            .toList()

        return ImageConversionResult(
            images = images,
            matchedImagesCount = matchedImageCount,
        )
    }

    private fun fetchFaireOnlyOptionImages(
        session: ReadSession,
        existingFaireProduct: InternalProduct,
        existingProductImageTokensToSync: Set<Token<IMAGE>>,
        matchedFaireOptionTokens: Set<String>,
        posProductImagesSize: Int,
    ): List<Image> {
        // Get URLs of images that are used by Faire-only (unmatched) options
        val faireOnlyOptionImageUrls = existingFaireProduct.options
            .asSequence()
            .filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
            .filter { it.token !in matchedFaireOptionTokens }
            .flatMap { option -> option.internalImages }
            .mapToSet { it.url }

        // Find product-level images that:
        // 1. Are only used by Faire-only options (not by any matched options)
        // 2. Are not already included in the images to sync
        return existingFaireProduct.internalImages
            .asSequence()
            .filter { productImage ->
                val imageUrl = productImage.url
                val imageToken = productImage.token!!.toToken<IMAGE>()

                imageUrl in faireOnlyOptionImageUrls &&
                    imageToken !in existingProductImageTokensToSync
            }
            .mapIndexed { index, faireImage ->
                Image(
                    token = faireImage.token,
                    url = faireImage.url,
                    sequence = posProductImagesSize + index.toLong(),
                    type = Image.Type.PRODUCT,
                    tags = faireImage.tags,
                )
            }.toList()
    }

    private fun formatProductName(
        posProductName: String?,
    ): String? {
        return posProductName?.take(FAIRE_PRODUCT_NAME_MAX_LENGTH)
    }

    private fun formatProductDescription(
        posProductDescription: String?,
    ): String? {
        // If the description is null, provide an empty string since null description updates get ignored.
        return HtmlCleaner.htmlToText(posProductDescription) ?: ""
    }

    internal fun buildBrandProductOptionUpdateForOptionCreation(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        idempotencePrefix: String,
        dbPriceConversionSetting: DbPriceConversionSetting,
        variationNamesMap: Map<String, String>,
        isDefault: Boolean,
        lifecycleState: LifecycleState,
        hasTesters: Boolean,
        faireProductUnitMultiplier: Long?,
        preorderFields: PreorderOptionFields?,
    ): BrandProductOptionUpdate {
        val image = dbPosProductOption.imagesV2
            .firstOrNull { it.isPosImageEligibleForShopifyImport(session) }
            ?.toOptionImage()

        val createInternalProductOption = toFaireCreateInternalProductOption(
            session = session,
            dbPosProductOption = dbPosProductOption,
            dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, dbPosProductOption.pos_link_id),
            faireProductUnitMultiplier = faireProductUnitMultiplier,
            idempotencePrefix = idempotencePrefix,
            imagePushResult = ImagePushResult(mapOf()), // not used for product option creation
            dbPriceConversionSetting = dbPriceConversionSetting,
            variationNamesMap = variationNamesMap,
            isDefault = isDefault,
            lifecycleState = lifecycleState,
            availableUnits = null,
            preorderFields = preorderFields,
        )

        return with(createInternalProductOption) {
            BrandProductOptionUpdate(
                idempotenceToken = idempotenceToken,
                variations = variations.map { variation ->
                    ProductVariation(
                        name = variation.name,
                        value_ = variation.value_,
                    )
                },
                lifecycleState = lifecycleState,
                brandCode = sku,
                gtin = gtin,
                hasTesters = hasTesters,
                images = listOfNotNull(image),
                prices = prices.map { price ->
                    val currencyUnit = price.retailPrice?.currencyUnit()
                        ?: price.wholesalePrice?.currencyUnit()
                        ?: throw IllegalStateException("no currency found")

                    ProductOption.Price(
                        retailPrice = price.retailPrice,
                        wholesalePrice = price.wholesalePrice,
                        geoConstraint = geoSpecificPricing
                            .getDominantPriceGeoConstraintForCurrencyUnitOrThrow(currencyUnit)
                            .toGeoConstraint(),
                    )
                },
                tariffCode = tariffCode,
                measurements = Measurements(
                    massUnit = massUnit,
                    weight = weight,
                ),
                orderabilityType = orderabilityType,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
                stopSellingAt = stopSellingAt,
            )
        }
    }

    private fun toFaireCreateInternalProductOption(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        dbBrandLink: DbBrandLink?,
        faireProductUnitMultiplier: Long?,
        idempotencePrefix: String,
        imagePushResult: ImagePushResult,
        dbPriceConversionSetting: DbPriceConversionSetting,
        variationNamesMap: Map<String, String>,
        isDefault: Boolean,
        lifecycleState: LifecycleState,
        availableUnits: Long?,
        preorderFields: PreorderOptionFields?,
    ): CreateInternalProductOption {
        val variations = if (isDefault) {
            listOf()
        } else {
            dbPosProductOption.variations.map { Variation(variationNamesMap.getValue(it.name), it.value) }
        }

        val gtinConversion = classifyShopifyGtin(dbPosProductOption.upc)
        val idempotenceToken = idempotencePrefix + "_" + dbPosProductOption.external_id // external ids are unique

        val brandToken = dbBrandLink?.faire_brand?.token

        val caseSizeDivisor = if (dbBrandLink != null && brandToken != null) {
            shopifyProductCaseSizeResolver.resolve(
                shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                faireProductUnitMultiplier = faireProductUnitMultiplier,
                defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
            )
        } else {
            logger.warn(
                message = "Brand link or brand token is null during product option creation",
                metadata = mapOf(
                    "posProductOptionId" to dbPosProductOption.id,
                    "posProductOptionExternalId" to dbPosProductOption.external_id,
                    "posLinkId" to dbPosProductOption.pos_link_id,
                    "dbBrandLinkIsNull" to (dbBrandLink == null),
                    "brandTokenIsNull" to (brandToken == null),
                ),
            )
            1L
        }

        // This function is currently only being called during a catalog import, which creates products on Faire for
        // the first time. As such, we assume there is no existing prices on Faire for the products to calculate
        // the preserved margin on Faire. Hence, we use the price conversion setting attached to the catalog import to
        // calculate the wholesale and retail prices on Faire.
        val priceConversionSettingData = dbPriceConversionSetting.toDataObject()
        val currencyToPercentages = settings.get(SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES).associateWith {
            ShopifyToFaireProductPriceConverter.Percentages(
                retailPricePercentage = priceConversionSettingData.retailPricePercentage.toBigDecimalWithScale(),
                wholesalePricePercentage = priceConversionSettingData.wholesalePricePercentage.toBigDecimalWithScale(),
            )
        }
        return CreateInternalProductOption(
            idempotenceToken = idempotenceToken,
            variations = variations,
            lifecycleState = lifecycleState,
            imageTokens = dbPosProductOption.imagesV2.mapNotNull { dbPosImage ->
                dbPosImage.externalId?.let { imagePushResult.imageExternalIdToToken[it]?.id }
            },
            sku = dbPosProductOption.sku,
            gtin = (gtinConversion as? ShopifyGtinConversion.Valid)?.gtin?.code,
            prices = shopifyToFaireProductPriceConverter.convertPricesWithShopCurrenciesCoverageCheck(
                session = session,
                dbPosProductOption = dbPosProductOption,
                currencyToPercentages = currencyToPercentages,
                caseSizeDivisor = caseSizeDivisor,
            ),
            tariffCode = dbPosProductOption.harmonized_system_code,
            // convert mass if it is not zero or null
            weight = if (dbPosProductOption.mass != 0.0 && dbPosProductOption.mass != null) {
                dbPosProductOption.mass
            } else {
                null
            },
            massUnit = if (dbPosProductOption.mass != 0.0 && dbPosProductOption.mass != null) {
                dbPosProductOption.mass_unit
            } else {
                null
            },
            availableUnits = availableUnits,
            orderabilityType = preorderFields?.orderabilityType,
            expectedShipDate = preorderFields?.expectedShipDate,
            expectedShipWindowDays = preorderFields?.expectedShipWindowDays,
            stopSellingAt = preorderFields?.stopSellingAt,
        )
    }

    /**
     * Calculates Faire variation names from Shopify ones, accounting for a couple differences:
     * 1) Shopify's 'default' variant has 1 option with {name = "Title", value = "default"}
     *
     * So we convert this into an empty VariationMap
     *
     * 2) Faire does not permit duplicate case-insensitive variation names.
     *
     * So this de-duplicates any case-insensitive variation names by appending numbers to make them unique in
     * a case-insensitive way.
     *
     * Example:
     *    (Color, color) will produce a map of:
     *    Color -> Color-1
     *    color -> color-2
     */
    fun computeVariationMapAndNames(
        session: ReadSession,
        variationOrderings: MutableList<DbPosVariationOrdering>,
        options: List<DbPosProductOption>,
    ): VariationMapAndNamesMap {
        fun isShopifyDefaultVariant(): Boolean {
            return variationOrderings.size == 1 &&
                variationOrderings.single().name == SHOPIFY_DEFAULT_OPTION_NAME &&
                variationOrderings.single().values.size == 1 &&
                variationOrderings.single().values.single() == SHOPIFY_DEFAULT_OPTION_VALUE
        }

        if (isShopifyDefaultVariant()) {
            return VariationMapAndNamesMap(
                variationMap = ProductVariationMap(),
                variationNamesMap = mapOf(),
            )
        }

        val nameCounts = variationOrderings.groupingBy { it.name.lowercase() }.eachCount()
        val nameIndexMap = mutableMapOf<String, Int>()
        val computedVariationNameMap = variationOrderings.associate { dbPosVariationOrdering ->
            val normalizedName = dbPosVariationOrdering.name.lowercase()
            val newVariationName = if (nameCounts.getValue(normalizedName) == 1) {
                // unique name
                dbPosVariationOrdering.name
            } else {
                val index = nameIndexMap.getOrElse(normalizedName) { 1 }
                nameIndexMap[normalizedName] = index + 1
                "${dbPosVariationOrdering.name}-$index"
            }
            dbPosVariationOrdering.name to newVariationName
        }

        val variationMap = buildVariationMap(session, computedVariationNameMap, variationOrderings, options)

        return VariationMapAndNamesMap(
            variationMap = variationMap,
            variationNamesMap = computedVariationNameMap,
        )
    }

    private fun buildVariationMap(
        session: ReadSession,
        computedVariationNameMap: Map<String, String>,
        variationOrderings: MutableList<DbPosVariationOrdering>,
        options: List<DbPosProductOption>,
    ): ProductVariationMap {
        fun buildEntry(
            variationOrdering: DbPosVariationOrdering,
            computedVariationNameMap: Map<String, String>,
            optionValuesToCreateByName: Map<String, List<String>>,
        ): Entry {
            val name = computedVariationNameMap.getValue(variationOrdering.name)
            val relevantValues = variationOrdering.values.filter { it in optionValuesToCreateByName.getValue(name) }
            return Entry(name, relevantValues)
        }

        val optionValuesToCreateByName = options.flatMap { it.variations }
            .groupBy({ computedVariationNameMap.getValue(it.name) }, { it.value })

        return ProductVariationMap(
            variationOrderings.map { buildEntry(it, computedVariationNameMap, optionValuesToCreateByName) },
        )
    }

    sealed interface ConversionResult {
        data class Success(
            val product: CreateInternalProduct,
            val faireIdempotenceTokenToShopifyIdMap: Map<String, String>,
            val posProductUpdatedAt: Instant? = null,
            val outOfStockPolicyResolution: OutOfStockPolicyResolution? = null,
            val preorderPosProductOptionIds: Set<Id<DbPosProductOption>>? = null,
            val appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>> = setOf(),
        ) : ConversionResult

        class Skip(val message: String) : ConversionResult

        class Failure(val message: String, val productVariantsCount: Int) : ConversionResult
    }

    data class ImageConversionResult(
        val images: List<Image>,
        val matchedImagesCount: Int,
    )

    /**
     * Determines the product's made in country based on its options.
     * Only returns a country if ALL options have the same country of origin.
     * Returns null if options have different countries or if any option lacks country data.
     */
    private fun determineProductMadeInCountry(
        session: ReadSession,
        posProduct: DbPosProduct,
        posProductOptions: List<DbPosProductOption>,
    ): Country? {
        if (posProductOptions.isEmpty()) {
            return null
        }

        val brandToken = BrandLinkQueries.findActiveBrandTokenByPosLinkId(
            session = session,
            posLinkId = posProductOptions.firstOrNull()!!.pos_link_id,
        )

        if (brandToken == null) {
            return null
        }

        return madeInCountrySharedByOptions(session, posProduct, posProductOptions)
    }

    private fun madeInCountrySharedByOptions(
        session: ReadSession,
        posProduct: DbPosProduct,
        posProductOptions: List<DbPosProductOption>,
    ): Country? {
        val madeInCountry = posProductOptions.mapToSet { it.countryOfOrigin }.singleOrNull()
        if (madeInCountry != null) {
            logger.info("Setting MadeInCountry for PosProduct External ID = ${posProduct.external_id} to [${madeInCountry.iso3166alpha3}]")
        }
        return madeInCountry
    }

    companion object {
        const val FAIRE_PRODUCT_NAME_MAX_LENGTH = 255
        const val SHOPIFY_DEFAULT_OPTION_NAME = "Title"
        const val SHOPIFY_DEFAULT_OPTION_VALUE = "Default Title"
    }
}

internal data class ContentSyncProductUpdateConversion(
    val productUpdate: BrandProductUpdate,
    val invalidGtinsByProductOptionToken: Map<Token<PRODUCT_OPTION>, ShopifyGtinConversion.Invalid>,
)

private data class ContentSyncProductOptionUpdateConversion(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productOptionUpdate: BrandProductOptionUpdate,
    val invalidGtin: ShopifyGtinConversion.Invalid?,
)

internal sealed interface ShopifyGtinConversion {
    data object Empty : ShopifyGtinConversion

    data class Valid(val gtin: GlobalTradeItemNumber) : ShopifyGtinConversion

    data class Invalid(
        val rawUpc: String,
        val validationError: GlobalTradeItemNumber.ValidationError,
    ) : ShopifyGtinConversion
}

internal fun classifyShopifyGtin(rawUpc: String?): ShopifyGtinConversion {
    val trimmedUpc = rawUpc?.trim()
    if (trimmedUpc.isNullOrEmpty()) {
        return ShopifyGtinConversion.Empty
    }

    return when (val result = GlobalTradeItemNumber.create(trimmedUpc)) {
        is GlobalTradeItemNumber -> ShopifyGtinConversion.Valid(result)
        is GlobalTradeItemNumber.ValidationError -> ShopifyGtinConversion.Invalid(
            rawUpc = rawUpc,
            validationError = result,
        )
    }
}

internal data class VariationMapAndNamesMap(
    val variationMap: ProductVariationMap,
    val variationNamesMap: Map<String, String>,
)

internal fun DbPosImageV2.toOptionImage(): Image {
    return Image(
        url = externalUrl,
        sequence = 1, // always 1 since Faire supports only one image per option
        type = Image.Type.PRODUCT,
    )
}
