package com.faire.shop_integration.faire.brand.sync.price

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.Page
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductPriceSettings
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PaginationData
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.Settings
import com.faire.shop_integration.AllProductOptionPriceSyncPreview
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewRequest
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewResponse
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.converters.ShopifyNonSourceOfTruthPriceUtils
import com.faire.shop_integration.converters.ShopifyToFaireProductPriceConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionPrice
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionPriceQueries
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchSearchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.PosImageV2Queries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionPriceQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.util.PosQueryUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit as JodaCurrencyUnit

@Singleton
internal class AllProductOptionPriceSyncPreviewFetcher @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val shopifyToFaireProductPriceConverter: ShopifyToFaireProductPriceConverter,
    private val transactor: Transactor,
    private val shopifyProductCaseSizeResolver: ShopifyProductCaseSizeResolver,
    private val shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>,
    private val settings: Settings,
) {
    internal fun fetchProductShopifyPrices(
        productToken: Token<PRODUCT>,
    ): ShopifyPricesResult? {
        val dbBrandLinkId = brandLinkScoping.brandLinkId
        val brandToken = brandLinkScoping.faireBrandToken

        return transactor.callReplicaReadOnly { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByTokenOrNull(session, productToken) ?: return@callReplicaReadOnly null
            if (dbFaireProduct.brand_token != brandToken) {
                throw forbidden("Product does not belong to brand")
            }

            val dbPriceConversionSetting = BrandLinkQueries.getPriceSyncInfoById(
                session = session,
                id = dbBrandLinkId,
            ).priceConversionSetting.toDataObject()
            val dbBrandLink = session.load<DbBrandLink>(dbBrandLinkId)

            val dbFaireOptionTokens = dbFaireProduct.undeletedOptions.map { it.token }
            if (dbFaireOptionTokens.isEmpty()) {
                return@callReplicaReadOnly null
            }

            val dbMatchesByFaireOptionToken = BrandProductOptionMatchQueries
                .findMatchedByFaireOptionTokens(
                    session = session,
                    brandLinkId = dbBrandLinkId,
                    faireOptionTokens = dbFaireOptionTokens,
                )
                .filter { it.posProductOptionId != null }
                .associateBy { it.faireProductOptionToken }
            if (dbMatchesByFaireOptionToken.isEmpty()) {
                return@callReplicaReadOnly null
            }

            val shopCurrency = FaireBrandQueries.getShopCurrency(session, brandToken)
            val currenciesToFetch = listOf(shopCurrency, JodaCurrencyUnit.USD).distinct()
            val dbPosOptionIds = dbMatchesByFaireOptionToken.values.mapNotNull { it.posProductOptionId }.distinct()
            val dbPosPricesByOptionId = PosProductOptionPriceQueries.findByPosProductOptionIdsAndCurrencies(
                session = session,
                posProductOptionIds = dbPosOptionIds,
                currencyCodes = currenciesToFetch.map { it.code },
            )
            val dbPosOptionsById = PosProductOptionQueries.findByIds(session, dbPosOptionIds)
                .associateBy { it.id }
            val dbFairePricesByOptionToken = FaireBrandProductOptionPriceQueries.findByProductOptionTokensAndCurrencies(
                session = session,
                productOptionTokens = dbMatchesByFaireOptionToken.keys,
                currencies = currenciesToFetch,
            )

            val unitMultiplier = shopifyProductCaseSizeResolver.resolve(
                shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                faireProductUnitMultiplier = dbFaireProduct.unitMultiplier,
                defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
            )

            val optionPrices = mutableMapOf<String, ShopifyOptionPricesResult>()

            for ((faireOptionToken, dbMatch) in dbMatchesByFaireOptionToken) {
                val posOptionId = dbMatch.posProductOptionId ?: continue
                val dbPosOption = dbPosOptionsById[posOptionId] ?: continue
                val dbPosOptionPrices = dbPosPricesByOptionId[posOptionId].orEmpty()
                if (dbPosOptionPrices.isEmpty()) {
                    continue
                }

                val dbFaireOptionPrices = dbFairePricesByOptionToken[faireOptionToken].orEmpty()
                val currencyToUse = findCurrencyToUse(
                    session = session,
                    currenciesToFetch = currenciesToFetch,
                    dbFaireOptionPrices = dbFaireOptionPrices,
                    dbPosOptionPrices = dbPosOptionPrices,
                    faireProductOptionToken = faireOptionToken,
                )

                val convertedPrice = calculateConvertedPrice(
                    session = session,
                    brandToken = brandToken,
                    currencyToUse = currencyToUse,
                    dbFaireOptionPrices = dbFaireOptionPrices,
                    dbPosOption = dbPosOption,
                    unitMultiplier = unitMultiplier,
                    newPriceConversionSetting = dbPriceConversionSetting,
                    preserveCustomMarginOnFaire = true,
                    marginToPreserveOnFaire = null,
                ) ?: continue

                val wholesalePrice = convertedPrice.wholesalePrice
                val retailPrice = convertedPrice.retailPrice
                if (wholesalePrice == null || retailPrice == null) {
                    continue
                }

                optionPrices[faireOptionToken.id] = ShopifyOptionPricesResult(
                    wholesalePrice = wholesalePrice,
                    retailPrice = retailPrice,
                )
            }

            if (optionPrices.isEmpty()) {
                return@callReplicaReadOnly null
            }

            ShopifyPricesResult(
                optionPrices = optionPrices,
            )
        }
    }

    fun fetchAllProductPriceSyncPreview(
        query: String?,
        pageNumber: Long,
        pageSize: Long,
        linkedStatus: GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter,
        preserveCustomMarginOnFaire: Boolean,
        retailPricePercentage: Long?,
        wholesalePricePercentage: Long?,
        priceSyncSelection: PriceSyncPreferenceSelection? = null,
    ): GetAllProductOptionPriceSyncPreviewResponse {
        val dbBrandLinkId = brandLinkScoping.brandLinkId
        val dbPosLinkId = brandLinkScoping.posLinkId
        val brandToken = brandLinkScoping.faireBrandToken

        return transactor.callReplicaReadOnly { session ->
            val shopCurrency = FaireBrandQueries.getShopCurrency(session, brandToken)

            val (totalResults, dbPosProductOptions) = fetchPosProductOptions(
                session = session,
                linkedStatus = linkedStatus,
                query = query,
                pageNumber = pageNumber,
                pageSize = pageSize,
                dbBrandLinkId = dbBrandLinkId,
                dbPosLinkId = dbPosLinkId,
            )

            val paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                totalResults = totalResults,
                pageCount = Page.calculatePageCount(totalResults = totalResults, pageSize = pageSize),
            )

            if (dbPosProductOptions.isEmpty()) {
                return@callReplicaReadOnly GetAllProductOptionPriceSyncPreviewResponse(
                    productPriceSyncPreviews = listOf(),
                    paginationData = paginationData,
                )
            }

            val currenciesToFetch = listOf(shopCurrency, JodaCurrencyUnit.USD).distinct()

            val posProductsAndImages = getPosProductsAndImages(session, dbPosProductOptions)
            val dbMatches = getProductMatches(session, dbBrandLinkId, dbPosProductOptions)
            val faireProductData = getFaireProductData(session, dbMatches)
            val prices = getProductPrices(
                session = session,
                dbPosProductOptions = dbPosProductOptions,
                faireProductData = faireProductData,
                currenciesToFetch = currenciesToFetch,
            )

            val effectivePreserveMargin =
                resolveEffectivePreserveMargin(priceSyncSelection, preserveCustomMarginOnFaire)

            val priceConversionSettings = buildPriceConversionSettings(
                session = session,
                dbBrandLinkId = dbBrandLinkId,
                preserveCustomMarginOnFaire = effectivePreserveMargin,
                retailPricePercentage = retailPricePercentage,
                wholesalePricePercentage = wholesalePricePercentage,
            )

            val previews = buildPriceSyncPreviews(
                session = session,
                dbPosProductOptions = dbPosProductOptions,
                dbPosProductsAndImages = posProductsAndImages,
                dbMatches = dbMatches,
                faireProductData = faireProductData,
                prices = prices,
                priceConversionSettings = priceConversionSettings,
                currenciesToFetch = currenciesToFetch,
                brandToken = brandToken,
                effectivePreserveMargin = effectivePreserveMargin,
                priceSyncSelection = priceSyncSelection,
            )

            GetAllProductOptionPriceSyncPreviewResponse(
                productPriceSyncPreviews = previews,
                paginationData = paginationData,
            )
        }
    }

    private fun resolveEffectivePreserveMargin(
        priceSyncSelection: PriceSyncPreferenceSelection?,
        preserveCustomMarginOnFaire: Boolean,
    ): Boolean {
        if (priceSyncSelection == null) {
            return preserveCustomMarginOnFaire
        }
        return when (priceSyncSelection) {
            PriceSyncPreferenceSelection.PRICE_SYNC_DEFAULT_SYNCING -> false
            PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING,
            PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            -> true
            PriceSyncPreferenceSelection.PRICE_SYNC_PREFERENCE_SELECTION_UNKNOWN -> preserveCustomMarginOnFaire
        }
    }

    private fun fetchPosProductOptions(
        session: ReadSession,
        linkedStatus: GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter,
        query: String?,
        pageNumber: Long,
        pageSize: Long,
        dbBrandLinkId: Id<DbBrandLink>,
        dbPosLinkId: Id<DbPosLink>,
    ): Pair<Long, List<DbPosProductOption>> {
        return when (linkedStatus) {
            GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY -> {
                val matchesResults = BrandProductOptionMatchSearchQueries.getPaginatedOptionMatches(
                    session = session,
                    brandLinkId = dbBrandLinkId,
                    query = query,
                    pageSize = pageSize.toInt(),
                    pageNumber = pageNumber.toInt(),
                    state = StateCategory.LINKED,
                    brandOrderToken = null,
                    includeDeletedOptions = false,
                    unlinkedIncludesIgnored = false,
                )

                val posProductOptionIds = matchesResults.results.mapNotNull { it.posProductOptionId }
                val dbPosOptions = if (posProductOptionIds.isNotEmpty()) {
                    val dbPosOptionsById = PosProductOptionQueries.findByIds(session, posProductOptionIds)
                        .associateBy { it.id }
                    posProductOptionIds.mapNotNull { dbPosOptionsById[it] }
                } else {
                    listOf()
                }

                Pair(matchesResults.totalCount, dbPosOptions)
            }
            GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY ->
                findUnlinkedOptionsWithImportFilterPaginated(
                    session = session,
                    posLinkId = dbPosLinkId,
                    query = query,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )
            GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_STATUS_FILTER_UNKNOWN ->
                throw badRequest("Invalid linked status filter: $linkedStatus")
        }
    }

    private fun getPosProductsAndImages(
        session: ReadSession,
        dbPosProductOptions: List<DbPosProductOption>,
    ): PosProductsAndImages {
        val dbPosProductIds = dbPosProductOptions.map { it.productId }.distinct()

        val productNamesByProductId = PosProductQueries.findByIds(session, dbPosProductIds)
            .associateBy({ it.id }, { it.name })

        val imageUrlsByProductId = PosImageV2Queries.findByPosProductIds(session, dbPosProductIds)
            .groupBy { it.posProductId }
            .mapValues { (_, images) ->
                images.minByOrNull { it.id }?.let { it.externalUrl ?: it.sourceUrl }
            }

        return PosProductsAndImages(productNamesByProductId, imageUrlsByProductId)
    }

    private fun getProductMatches(
        session: ReadSession,
        dbBrandLinkId: Id<DbBrandLink>,
        dbPosProductOptions: List<DbPosProductOption>,
    ): Map<Id<DbPosProductOption>, DbBrandProductOptionMatch> {
        return BrandProductOptionMatchQueries.getByPosOptionIds(
            session = session,
            brandLinkId = dbBrandLinkId,
            posOptionIds = dbPosProductOptions.map { it.id },
        )
            .filter { it.match_status == MatchStatus.MATCHED && it.posProductOptionId != null }
            .associateBy { it.posProductOptionId!! }
    }

    private fun getFaireProductData(
        session: ReadSession,
        matches: Map<Id<DbPosProductOption>, DbBrandProductOptionMatch>,
    ): FaireProductData {
        val dbFaireProductOptionTokens = matches.values.map { it.faireProductOptionToken }.distinct()
        val dbFaireOptionsByToken = if (dbFaireProductOptionTokens.isNotEmpty()) {
            FaireBrandProductOptionQueries.findByTokens(session, dbFaireProductOptionTokens)
                .associateBy { it.token }
        } else {
            mapOf()
        }

        val dbFaireProductTokens = dbFaireOptionsByToken.values.map { it.productToken }.distinct()
        val dbFaireProductsByToken = if (dbFaireProductTokens.isNotEmpty()) {
            FaireBrandProductQueries.findByTokens(session, dbFaireProductTokens)
                .associateBy { it.token }
        } else {
            mapOf()
        }

        return FaireProductData(dbFaireOptionsByToken, dbFaireProductsByToken)
    }

    private fun getProductPrices(
        session: ReadSession,
        dbPosProductOptions: List<DbPosProductOption>,
        faireProductData: FaireProductData,
        currenciesToFetch: List<JodaCurrencyUnit>,
    ): ProductPrices {
        val faireProductOptionTokens = faireProductData.dbFaireOptionsByToken.keys.toList()

        val dbFairePricesByOptionToken = FaireBrandProductOptionPriceQueries.findByProductOptionTokensAndCurrencies(
            session = session,
            productOptionTokens = faireProductOptionTokens,
            currencies = currenciesToFetch,
        )

        val dbPosPricesByOptionId = PosProductOptionPriceQueries
            .findByPosProductOptionIdsAndCurrencies(
                session = session,
                posProductOptionIds = dbPosProductOptions.map { it.id },
                currencyCodes = currenciesToFetch.map { it.code },
            )

        return ProductPrices(dbFairePricesByOptionToken, dbPosPricesByOptionId)
    }

    private fun buildPriceConversionSettings(
        session: ReadSession,
        dbBrandLinkId: Id<DbBrandLink>,
        preserveCustomMarginOnFaire: Boolean,
        retailPricePercentage: Long?,
        wholesalePricePercentage: Long?,
    ): PriceConversionSettings {
        val dbPriceConversionSetting = BrandLinkQueries.getPriceSyncInfoById(session, dbBrandLinkId).priceConversionSetting

        val newPriceConversionSetting = if (retailPricePercentage != null && wholesalePricePercentage != null) {
            PriceConversionSetting(
                retailPricePercentage = retailPricePercentage,
                wholesalePricePercentage = wholesalePricePercentage,
            )
        } else {
            dbPriceConversionSetting.toDataObject()
        }

        val marginToPreserveOnFaire = if (preserveCustomMarginOnFaire) {
            dbPriceConversionSetting.toDataObject()
        } else {
            null
        }

        return PriceConversionSettings(
            newPriceConversionSetting = newPriceConversionSetting,
            marginToPreserveOnFaire = marginToPreserveOnFaire,
        )
    }

    private fun buildPriceSyncPreviews(
        session: ReadSession,
        dbPosProductOptions: List<DbPosProductOption>,
        dbPosProductsAndImages: PosProductsAndImages,
        dbMatches: Map<Id<DbPosProductOption>, DbBrandProductOptionMatch>,
        faireProductData: FaireProductData,
        prices: ProductPrices,
        priceConversionSettings: PriceConversionSettings,
        currenciesToFetch: List<JodaCurrencyUnit>,
        brandToken: Token<BRAND>,
        effectivePreserveMargin: Boolean,
        priceSyncSelection: PriceSyncPreferenceSelection?,
    ): List<AllProductOptionPriceSyncPreview> {
        return dbPosProductOptions.map { dbPosOption ->
            val dbPosProductName = dbPosProductsAndImages.productNamesByProductId[dbPosOption.productId]
            val dbMatch = dbMatches[dbPosOption.id]
            val dbFaireOption = dbMatch?.let { faireProductData.dbFaireOptionsByToken[it.faireProductOptionToken] }
            val dbFaireProduct = dbFaireOption?.let { faireProductData.dbFaireProductsByToken[it.productToken] }

            val posImageUrl = dbPosProductsAndImages.imageUrlsByProductId[dbPosOption.productId]
            val imageUrl = posImageUrl ?: dbFaireProduct?.display_image_url

            buildPriceSyncPreview(
                session = session,
                dbPosOption = dbPosOption,
                posProductName = dbPosProductName,
                faireProductName = dbFaireProduct?.name,
                imageUrl = imageUrl,
                faireProductUnitMultiplier = dbFaireProduct?.unitMultiplier,
                currenciesToFetch = currenciesToFetch,
                brandToken = brandToken,
                newPriceConversionSetting = priceConversionSettings.newPriceConversionSetting,
                effectivePreserveMargin = effectivePreserveMargin,
                marginToPreserveOnFaire = priceConversionSettings.marginToPreserveOnFaire,
                isLinked = dbMatch != null && dbMatch.isMatched(),
                dbFaireOptionPrices = dbFaireOption?.token?.let {
                    prices.dbFairePricesByOptionToken[it]
                }.orEmpty(),
                dbPosOptionPrices = prices.dbPosPricesByOptionId[dbPosOption.id].orEmpty(),
                faireProductOptionToken = dbFaireOption?.token,
                priceSyncSelection = priceSyncSelection,
            )
        }
    }

    private fun buildPriceSyncPreview(
        session: ReadSession,
        isLinked: Boolean,
        dbPosOption: DbPosProductOption,
        posProductName: String?,
        faireProductName: String?,
        imageUrl: String?,
        faireProductUnitMultiplier: Long?,
        dbFaireOptionPrices: List<DbFaireBrandProductOptionPrice>,
        dbPosOptionPrices: List<DbPosProductOptionPrice>,
        currenciesToFetch: List<JodaCurrencyUnit>,
        brandToken: Token<BRAND>,
        newPriceConversionSetting: PriceConversionSetting,
        effectivePreserveMargin: Boolean,
        marginToPreserveOnFaire: PriceConversionSetting?,
        faireProductOptionToken: Token<PRODUCT_OPTION>?,
        priceSyncSelection: PriceSyncPreferenceSelection?,
    ): AllProductOptionPriceSyncPreview {
        val dbBrandLink = session.load<DbBrandLink>(brandLinkScoping.brandLinkId)

        val shopifySellingMethod = dbBrandLink.shopifySellingMethod
        val defaultCaseSize = dbBrandLink.defaultCaseSize.toLong()

        val displayName = if (isLinked) (faireProductName ?: posProductName) else posProductName
        val unitMultiplier = shopifyProductCaseSizeResolver.resolve(
            shopifySellingMethod = shopifySellingMethod,
            faireProductUnitMultiplier = faireProductUnitMultiplier,
            defaultCaseSize = defaultCaseSize,
        )

        val currencyToUse = findCurrencyToUse(
            session = session,
            currenciesToFetch = currenciesToFetch,
            dbFaireOptionPrices = dbFaireOptionPrices,
            dbPosOptionPrices = dbPosOptionPrices,
            faireProductOptionToken = faireProductOptionToken,
        )

        val convertedPrice = calculateConvertedPrice(
            session = session,
            brandToken = brandToken,
            currencyToUse = currencyToUse,
            dbFaireOptionPrices = dbFaireOptionPrices,
            dbPosOption = dbPosOption,
            unitMultiplier = unitMultiplier,
            newPriceConversionSetting = newPriceConversionSetting,
            preserveCustomMarginOnFaire = effectivePreserveMargin && isLinked,
            marginToPreserveOnFaire = if (isLinked) marginToPreserveOnFaire else null,
        )

        val dbFairePrice = dbFaireOptionPrices.firstOrNull { it.currency == currencyToUse }
        val previousFaireWholesale = dbFairePrice?.wholesalePriceCents?.let {
            FaireMoney(amountCents = it, currency = currencyToUse.code)
        }
        val previousFaireRetail = dbFairePrice?.retailPriceCents?.let {
            FaireMoney(amountCents = it, currency = currencyToUse.code)
        }

        val minRatio = settings.get(brandToken, ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO)
        val maxRatio = settings.get(brandToken, ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO)
        val updatedPrices = if (priceSyncSelection == PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING && isLinked) {
            buildSotOnlyUpdatedPrices(
                session = session,
                convertedPrice = convertedPrice,
                dbFairePrice = dbFairePrice,
                currencyCode = currencyToUse.code,
                newPriceConversionSetting = newPriceConversionSetting,
                minRatio = minRatio,
                maxRatio = maxRatio,
            )
        } else {
            UpdatedPrices(wholesalePrice = convertedPrice?.wholesalePrice, retailPrice = convertedPrice?.retailPrice)
        }

        return AllProductOptionPriceSyncPreview(
            productName = displayName,
            imageUrl = imageUrl,
            isLinked = isLinked,
            unitMultiplier = unitMultiplier,
            previousWholesalePrice = previousFaireWholesale,
            updatedWholesalePrice = updatedPrices.wholesalePrice,
            previousRetailPrice = previousFaireRetail,
            updatedRetailPrice = updatedPrices.retailPrice,
        )
    }

    /**
     * For SOT_ONLY mode, the source-of-truth price field is updated using the converted price,
     * while the non-SOT field is left unchanged (echoing the current Faire price) unless the
     * resulting margin would be outside the allowed bounds.
     *
     * When the existing non-SOT price would result in a margin outside the configured bounds
     * (MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO to MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO), falls back
     * to the computed price instead of preserving the existing one.
     *
     * The SOT field is determined by which price percentage is 100% in [newPriceConversionSetting].
     */
    private fun buildSotOnlyUpdatedPrices(
        session: ReadSession,
        convertedPrice: InternalProductOption.Price?,
        dbFairePrice: DbFaireBrandProductOptionPrice?,
        currencyCode: String?,
        newPriceConversionSetting: PriceConversionSetting,
        minRatio: Double,
        maxRatio: Double,
    ): UpdatedPrices {
        if (convertedPrice == null) {
            return UpdatedPrices(wholesalePrice = null, retailPrice = null)
        }

        val adjustedPrice = ShopifyNonSourceOfTruthPriceUtils.getNonSotPriceOrFallback(
            session = session,
            dbExistingFairePrice = dbFairePrice,
            computedPrice = convertedPrice,
            currencyCode = currencyCode,
            priceConversionSetting = newPriceConversionSetting,
            minRatio = minRatio,
            maxRatio = maxRatio,
        )

        return UpdatedPrices(
            wholesalePrice = adjustedPrice.wholesalePrice,
            retailPrice = adjustedPrice.retailPrice,
        )
    }

    /**
     * Determines the currency to use for price conversion.
     *
     * For linked products (non-empty dbFaireOptionPrices), requires a currency that exists in both
     * Faire and POS prices; throws a bad request error if no such currency is found.
     *
     * For unlinked products (empty dbFaireOptionPrices), falls back to the first currency that has
     * POS prices, and ultimately to the first currency in the list if no prices are found.
     */
    private fun findCurrencyToUse(
        session: ReadSession,
        currenciesToFetch: List<JodaCurrencyUnit>,
        dbFaireOptionPrices: List<DbFaireBrandProductOptionPrice>,
        dbPosOptionPrices: List<DbPosProductOptionPrice>,
        faireProductOptionToken: Token<PRODUCT_OPTION>?,
    ): JodaCurrencyUnit {
        if (dbFaireOptionPrices.isNotEmpty()) {
            return currenciesToFetch.firstOrNull { currency ->
                val hasFairePrice = dbFaireOptionPrices.any { it.currency == currency }
                val hasPosPrice = dbPosOptionPrices.any { it.currency_code == currency.code }
                hasFairePrice && hasPosPrice
            } ?: throw badRequest(
                "No matching currency found for product option $faireProductOptionToken. " +
                    "Product option needs prices in one of: ${currenciesToFetch.joinToString { it.code }}",
            )
        }

        return currenciesToFetch.firstOrNull { currency ->
            dbPosOptionPrices.any { it.currency_code == currency.code }
        } ?: currenciesToFetch.first()
    }

    /**
     * Converts POS/Shopify prices to Faire prices using the configured price conversion settings.
     * This applies the retail and wholesale price percentages to convert from the Shopify price
     * to the corresponding Faire price that will be shown to retailers.
     *
     * If preserveCustomMarginOnFaire is true and the product is linked, it will preserve the existing
     * margin on Faire instead of using the new price conversion settings.
     */
    private fun calculateConvertedPrice(
        session: ReadSession,
        brandToken: Token<BRAND>,
        currencyToUse: JodaCurrencyUnit,
        dbFaireOptionPrices: List<DbFaireBrandProductOptionPrice>,
        dbPosOption: DbPosProductOption,
        unitMultiplier: Long,
        newPriceConversionSetting: PriceConversionSetting,
        preserveCustomMarginOnFaire: Boolean,
        marginToPreserveOnFaire: PriceConversionSetting?,
    ): InternalProductOption.Price? {
        val currencyToPercentages = mapOf(
            currencyToUse.toFaireCurrencyUnit() to shopifyToFaireProductPriceConverter.getPercentagesForCurrency(
                session = session,
                faireBrandToken = brandToken,
                currency = currencyToUse.toFaireCurrencyUnit(),
                dbFaireBrandProductOptionPrices = dbFaireOptionPrices,
                priceConversionSetting = newPriceConversionSetting,
                preserveMarginOnFaire = preserveCustomMarginOnFaire,
                marginToPreserveOnFaire = marginToPreserveOnFaire,
            ),
        )

        return shopifyToFaireProductPriceConverter.convertPrices(
            session = session,
            currencyToPercentages = currencyToPercentages,
            dbPosProductOption = dbPosOption,
            caseSizeDivisor = unitMultiplier,
        ).singleOrNull()
    }

    private fun findUnlinkedOptionsWithImportFilterPaginated(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        query: String?,
        pageNumber: Long,
        pageSize: Long,
    ): Pair<Long, List<DbPosProductOption>> {
        val escapedQuery = query?.let { "%${PosQueryUtils.sqlEscapeString(it)}%" }
        val pageOffset = (pageNumber - 1) * pageSize

        val totalCount = shopIntegrationDatabaseProvider.get().posProductOptionQueries.findUnlinkedOptionsWithImportFilterCount(
            brandLinkId = brandLinkScoping.brandLinkId.id,
            posLinkId = posLinkId.id,
            searchQuery = escapedQuery,
        ).executeAsOne()

        if (totalCount == 0L) {
            return Pair(0L, listOf())
        }

        val posOptionIds = shopIntegrationDatabaseProvider.get().posProductOptionQueries.findUnlinkedOptionsWithImportFilter(
            brandLinkId = brandLinkScoping.brandLinkId.id,
            posLinkId = posLinkId.id,
            searchQuery = escapedQuery,
            pageSize = pageSize,
            pageOffset = pageOffset,
        ).executeAsList().map { Id.of<DbPosProductOption>(it) }

        if (posOptionIds.isEmpty()) {
            return Pair(totalCount, listOf())
        }

        val dbPosOptionsById = PosProductOptionQueries.findByIds(session, posOptionIds).associateBy { it.id }
        val dbPosOptions = posOptionIds.mapNotNull { dbPosOptionsById[it] }
        return Pair(totalCount, dbPosOptions)
    }

    private data class PosProductsAndImages(
        val productNamesByProductId: Map<Id<DbPosProduct>, String?>,
        val imageUrlsByProductId: Map<Id<DbPosProduct>, String?>,
    )

    private data class FaireProductData(
        val dbFaireOptionsByToken: Map<Token<PRODUCT_OPTION>, DbFaireBrandProductOption>,
        val dbFaireProductsByToken: Map<Token<PRODUCT>, DbFaireBrandProduct>,
    )

    private data class ProductPrices(
        val dbFairePricesByOptionToken: Map<Token<PRODUCT_OPTION>, List<DbFaireBrandProductOptionPrice>>,
        val dbPosPricesByOptionId: Map<Id<DbPosProductOption>, List<DbPosProductOptionPrice>>,
    )

    private data class PriceConversionSettings(
        val newPriceConversionSetting: PriceConversionSetting,
        val marginToPreserveOnFaire: PriceConversionSetting?,
    )

    private data class UpdatedPrices(
        val wholesalePrice: FaireMoney?,
        val retailPrice: FaireMoney?,
    )

    internal data class ShopifyPricesResult(
        val optionPrices: Map<String, ShopifyOptionPricesResult>,
    )

    internal data class ShopifyOptionPricesResult(
        val wholesalePrice: FaireMoney?,
        val retailPrice: FaireMoney?,
    )
}
