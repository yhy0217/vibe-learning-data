package com.faire.test.shop_integration.brands_shopify

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.retailers.pos.internal.GetBrandAutoCreationAndStatusSyncReleaseStatusRequest
import com.faire.retailers.pos.internal.GetShopifyProductCountRequest
import com.faire.retailers.pos.internal.GetShopifyProductCountResponse
import com.faire.shop_integration.BatchAssignShopifyFslSettingRequest
import com.faire.shop_integration.BatchAssignShopifyFslSettingResponse
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImportsResponse
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandOrderMatchDetailsRequest
import com.faire.shop_integration.BrandOrderMatchDetailsResponse
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest
import com.faire.shop_integration.BrandProductOptionMatchSearchResponse
import com.faire.shop_integration.BrandShopifyProductTagsResponse
import com.faire.shop_integration.CancelBrandCatalogImportRequest
import com.faire.shop_integration.CancelBrandOrderSyncRequest
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewRequest
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewResponse
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.GetBrandLinkSummaryResponse
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsResponse
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesResponse
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse
import com.faire.shop_integration.GetProductAutoCreationAndStatusSyncMigrationStageResponse
import com.faire.shop_integration.GetShopifyBrandAppReauthorizeRedirectResponse
import com.faire.shop_integration.GetShopifyImportsRequest
import com.faire.shop_integration.GetShopifyImportsResponse
import com.faire.shop_integration.GetShopifyPricesResponse
import com.faire.shop_integration.GetShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.LinkBrandShopifyAppResponse
import com.faire.shop_integration.PosLocationsResponse
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse
import com.faire.shop_integration.PushShopifyTestOrderResponse
import com.faire.shop_integration.RetailerPosGetBrandSettingsResponse
import com.faire.shop_integration.RetailerPosMatchResponse
import com.faire.shop_integration.RetailerPosMatchSearchResponse
import com.faire.shop_integration.RetailerPosRunSkuMatcherResponse
import com.faire.shop_integration.RetailerPosUnlinkMatchesResponse
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsResponse
import com.faire.shop_integration.RetryBrandCatalogImportRequest
import com.faire.shop_integration.SearchProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.SearchProductsToImportResponse
import com.faire.shop_integration.SyncBrandOrdersRequest
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementRequest
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.faire.brand.BrandPushShopifyTestOrderAction
import com.faire.shop_integration.faire.brand.GetBrandSummaryAction
import com.faire.shop_integration.faire.brand.catalog.CancelBrandCatalogImportAction
import com.faire.shop_integration.faire.brand.catalog.CreateBrandCatalogImportAction
import com.faire.shop_integration.faire.brand.catalog.GetBrandCatalogImportsAction
import com.faire.shop_integration.faire.brand.catalog.GetShopifyImportsAction
import com.faire.shop_integration.faire.brand.catalog.GetShopifyProductTagsAction
import com.faire.shop_integration.faire.brand.catalog.RetryBrandCatalogImportAction
import com.faire.shop_integration.faire.brand.catalog.SearchProductsToImportAction
import com.faire.shop_integration.faire.brand.catalog.sync.CompleteProductAutoCreationAndStatusSyncMigrationStageAction
import com.faire.shop_integration.faire.brand.catalog.sync.GetProductAutoCreationAndStatusSyncMigrationStageAction
import com.faire.shop_integration.faire.brand.catalog.sync.GetProductAutoCreationAndStatusSyncReleaseStatusAction
import com.faire.shop_integration.faire.brand.catalog.sync.ProductsToImportForSalesChannelV2Action
import com.faire.shop_integration.faire.brand.order_match.CancelBrandOrderSyncAction
import com.faire.shop_integration.faire.brand.order_match.GetBrandOrderMatchDetailsAction
import com.faire.shop_integration.faire.brand.order_match.SyncBrandOrderAction
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchAction
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchesSearchAction
import com.faire.shop_integration.faire.brand.product_match.BrandSearchPosCatalogMatchAction
import com.faire.shop_integration.faire.brand.product_match.GetBrandMatchedPosProductOptionDetailsAction
import com.faire.shop_integration.faire.brand.product_match.GetBrandMatchedPosProductOptionPriceCurrenciesAction
import com.faire.shop_integration.faire.brand.product_match.UnlinkMatchesAction
import com.faire.shop_integration.faire.brand.sync.price.GetAllProductOptionPriceSyncPreviewAction
import com.faire.shop_integration.faire.brand.sync.price.GetBrandSourceOfTruthPriceAction
import com.faire.shop_integration.faire.brand.sync.price.ShopifyPricesAction
import com.faire.shop_integration.faire.brand.widget.GetShopifyWidgetAppProxyEnablementAction
import com.faire.shop_integration.faire.brand.widget.UpdateShopifyWidgetAppProxyEnablementAction
import com.faire.shop_integration.fsl_settings.BatchAssignShopifyFslSettingAction
import com.faire.shop_integration.link.GetBrandSettingsAction
import com.faire.shop_integration.link.UpdateBrandSettingsAction
import com.faire.shop_integration.link.brand.GetShopifyBrandAppReauthorizeRedirectAction
import com.faire.shop_integration.link.brand.LinkBrandToShopifyAction
import com.faire.shop_integration.link.internal.InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer
import com.faire.shop_integration.link.internal.InternalShopifyProductCountBlockingServer
import com.faire.shop_integration.location.GetPosLocationsAction
import com.faire.shop_integration.match.RunSkuMatcherAction
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandsShopifyActionDelegates @Inject internal constructor(
    private val syncBrandOrderAction: SyncBrandOrderAction,
    private val pushShopifyTestOrderAction: BrandPushShopifyTestOrderAction,
    private val cancelBrandCatalogImportAction: CancelBrandCatalogImportAction,
    private val getShopifyImportsAction: GetShopifyImportsAction,
    private val createBrandCatalogImportAction: CreateBrandCatalogImportAction,
    private val getBrandCatalogImportsAction: GetBrandCatalogImportsAction,
    private val searchProductsToImportAction: SearchProductsToImportAction,
    private val getProductAutoCreationAndStatusSyncReleaseStatusAction:
    GetProductAutoCreationAndStatusSyncReleaseStatusAction,
    private val getProductAutoCreationAndStatusSyncMigrationStageAction:
    GetProductAutoCreationAndStatusSyncMigrationStageAction,
    private val completeProductAutoCreationAndStatusSyncMigrationStageAction:
    CompleteProductAutoCreationAndStatusSyncMigrationStageAction,
    private val updateShopifyWidgetAppProxyEnablementAction: UpdateShopifyWidgetAppProxyEnablementAction,
    private val getShopifyWidgetAppProxyEnablementAction: GetShopifyWidgetAppProxyEnablementAction,
    private val internalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer:
    InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer,
    private val batchAssignShopifyFslSettingAction: BatchAssignShopifyFslSettingAction,
    private val brandProductOptionMatchAction: BrandProductOptionMatchAction,
    private val brandProductOptionMatchesSearchAction: BrandProductOptionMatchesSearchAction,
    private val brandSearchPosCatalogMatchAction: BrandSearchPosCatalogMatchAction,
    private val cancelBrandOrderSyncAction: CancelBrandOrderSyncAction,
    private val getAllProductOptionPriceSyncPreviewAction: GetAllProductOptionPriceSyncPreviewAction,
    private val getBrandMatchedPosProductOptionDetailsAction: GetBrandMatchedPosProductOptionDetailsAction,
    private val getBrandMatchedPosProductOptionPriceCurrenciesAction:
    GetBrandMatchedPosProductOptionPriceCurrenciesAction,
    private val getBrandOrderMatchDetailsAction: GetBrandOrderMatchDetailsAction,
    private val getBrandSettingsAction: GetBrandSettingsAction,
    private val getBrandSourceOfTruthPriceAction: GetBrandSourceOfTruthPriceAction,
    private val getBrandSummaryAction: GetBrandSummaryAction,
    private val getPosLocationsAction: GetPosLocationsAction,
    private val getShopifyBrandAppReauthorizeRedirectAction: GetShopifyBrandAppReauthorizeRedirectAction,
    private val getShopifyProductTagsAction: GetShopifyProductTagsAction,
    private val shopifyPricesAction: ShopifyPricesAction,
    private val internalShopifyProductCountBlockingServer: InternalShopifyProductCountBlockingServer,
    private val linkBrandToShopifyAction: LinkBrandToShopifyAction,
    private val productsToImportForSalesChannelV2Action: ProductsToImportForSalesChannelV2Action,
    private val retryBrandCatalogImportAction: RetryBrandCatalogImportAction,
    private val runSkuMatcherAction: RunSkuMatcherAction,
    private val unlinkMatchesAction: UnlinkMatchesAction,
    private val updateBrandSettingsAction: UpdateBrandSettingsAction,
) {
    fun syncBrandOrders(request: SyncBrandOrdersRequest): BrandOrderMatchDetailsResponse {
        return syncBrandOrderAction.handleRequest(request)
    }

    fun pushShopifyTestOrder(): PushShopifyTestOrderResponse {
        return pushShopifyTestOrderAction.handleRequest()
    }

    fun cancelBrandCatalogImport(request: CancelBrandCatalogImportRequest): BrandCatalogImport {
        return cancelBrandCatalogImportAction.cancelImport(request)
    }

    fun getShopifyImports(request: GetShopifyImportsRequest): GetShopifyImportsResponse {
        return getShopifyImportsAction.getShopifyImports(request)
    }

    fun createBrandCatalogImport(request: BrandCatalogImport, userToken: Token<USER>): BrandCatalogImport {
        return createBrandCatalogImportAction.handleRequest(request, userToken)
    }

    fun createBrandCatalogImportForShopifySalesChannel(request: BrandCatalogImport): BrandCatalogImport {
        return createBrandCatalogImportAction.createForShopifySalesChannel(request)
    }

    fun getBrandCatalogImports(maxResults: Int = 1): BrandCatalogImportsResponse {
        return getBrandCatalogImportsAction.handleRequest(maxResults)
    }

    fun searchProductsToImport(
        query: String?,
        searchBy: PosProductOptionSearchBy,
        pageNumber: Long,
        pageSize: Long,
    ): SearchProductsToImportResponse {
        return searchProductsToImportAction.searchPosProducts(
            query = query,
            searchBy = searchBy,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }

    fun getBrandAutoCreationAndStatusSyncReleaseStatus(): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return getProductAutoCreationAndStatusSyncReleaseStatusAction.getBrandAutoCreationAndStatusSyncReleaseStatus()
    }

    fun getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal():
        GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return getProductAutoCreationAndStatusSyncReleaseStatusAction
            .getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal()
    }

    fun getProductAutoCreationAndStatusSyncMigrationStage(): GetProductAutoCreationAndStatusSyncMigrationStageResponse {
        return getProductAutoCreationAndStatusSyncMigrationStageAction
            .getBrandProductAutoCreationAndStatusSyncMigrationStage()
    }

    fun completeBrandProductAutoCreationAndStatusSyncMigrationStage(
        request: ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest,
    ): ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse {
        return completeProductAutoCreationAndStatusSyncMigrationStageAction
            .completeBrandProductAutoCreationAndStatusSyncMigrationStage(request)
    }

    fun updateShopifyWidgetAppProxyEnablement(
        request: UpdateShopifyWidgetAppProxyEnablementRequest,
        brandToken: Token<BRAND>,
    ): UpdateShopifyWidgetAppProxyEnablementResponse {
        return updateShopifyWidgetAppProxyEnablementAction.updateAppProxyPreferences(
            request = request,
            brandToken = brandToken,
        )
    }

    fun getShopifyWidgetAppProxyEnablement(brandToken: Token<BRAND>): GetShopifyWidgetAppProxyEnablementResponse {
        return getShopifyWidgetAppProxyEnablementAction.appProxyEnabled(brandToken)
    }

    fun getShopifyProductAutoCreationAndStatusSyncReleaseStatus(
        request: GetBrandAutoCreationAndStatusSyncReleaseStatusRequest,
    ): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return internalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer
            .GetBrandAutoCreationAndStatusSyncReleaseStatus(request)
    }

    fun autoMatchBySku(): RetailerPosRunSkuMatcherResponse {
        return runSkuMatcherAction.autoMatchBySku()
    }

    fun batchAssignFslSettings(
        request: BatchAssignShopifyFslSettingRequest,
    ): BatchAssignShopifyFslSettingResponse {
        return batchAssignShopifyFslSettingAction.batchAssign(request)
    }

    fun cancelBrandOrderSync(request: CancelBrandOrderSyncRequest): BrandOrderMatchDetailsResponse {
        return cancelBrandOrderSyncAction.handleRequest(request)
    }

    fun getAllProductOptionPriceSyncPreview(
        query: String?,
        pageNumber: Long,
        pageSize: Long,
        linkedStatus: GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter,
        preserveCustomMarginOnFaire: Boolean,
        retailPricePercentage: Long?,
        wholesalePricePercentage: Long?,
        priceSyncPreferenceSelection: PriceSyncPreferenceSelection?,
    ): GetAllProductOptionPriceSyncPreviewResponse {
        return getAllProductOptionPriceSyncPreviewAction.handleRequest(
            query = query,
            pageNumber = pageNumber,
            pageSize = pageSize,
            linkedStatus = linkedStatus,
            preserveCustomMarginOnFaire = preserveCustomMarginOnFaire,
            retailPricePercentage = retailPricePercentage,
            wholesalePricePercentage = wholesalePricePercentage,
            priceSyncPreferenceSelection = priceSyncPreferenceSelection,
        )
    }

    fun getBrandMatchedPosProductOptionDetails(
        request: GetBrandMatchedPosProductOptionDetailsRequest,
    ): GetBrandMatchedPosProductOptionDetailsResponse {
        return getBrandMatchedPosProductOptionDetailsAction.handleRequest(request)
    }

    fun getBrandMatchedPosProductOptionPriceCurrencies(
        request: GetBrandMatchedPosProductOptionPriceCurrenciesRequest,
    ): GetBrandMatchedPosProductOptionPriceCurrenciesResponse {
        return getBrandMatchedPosProductOptionPriceCurrenciesAction.handleRequest(request)
    }

    fun getBrandOrderMatchDetails(request: BrandOrderMatchDetailsRequest): BrandOrderMatchDetailsResponse {
        return getBrandOrderMatchDetailsAction.handleRequest(request)
    }

    fun getBrandSettings(): RetailerPosGetBrandSettingsResponse {
        return getBrandSettingsAction.handleRequest()
    }

    fun getBrandSourceOfTruthPrice(): GetBrandSourceOfTruthPriceResponse {
        return getBrandSourceOfTruthPriceAction.handleRequest()
    }

    fun getBrandSummary(): GetBrandLinkSummaryResponse {
        return getBrandSummaryAction.handleRequest()
    }

    fun getPosLocations(activeOnly: Boolean?): PosLocationsResponse {
        return getPosLocationsAction.handleRequest(activeOnly)
    }

    fun getShopifyBrandAppReauthorizeRedirect(): GetShopifyBrandAppReauthorizeRedirectResponse {
        return getShopifyBrandAppReauthorizeRedirectAction.handleRequest()
    }

    fun getShopifyPrices(productId: Token<PRODUCT>): GetShopifyPricesResponse {
        return shopifyPricesAction.handleRequest(productId)
    }

    fun getShopifyProductCount(request: GetShopifyProductCountRequest): GetShopifyProductCountResponse {
        return internalShopifyProductCountBlockingServer.GetShopifyProductCount(request)
    }

    fun getShopifyProductTags(): BrandShopifyProductTagsResponse {
        return getShopifyProductTagsAction.handleRequest()
    }

    fun linkShopifyApp(
        brandToken: Token<BRAND>,
        shopifyStoreId: ShopifyStoreId,
        userToken: Token<USER>,
    ): LinkBrandShopifyAppResponse {
        return linkBrandToShopifyAction.linkShopifyApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
            userToken = userToken,
        )
    }

    fun matchProductOptions(request: BrandMatchRequest): RetailerPosMatchResponse {
        return brandProductOptionMatchAction.handleRequest(request)
    }

    fun retryBrandCatalogImport(request: RetryBrandCatalogImportRequest): BrandCatalogImport {
        return retryBrandCatalogImportAction.retryImport(request)
    }

    fun searchPosCatalogMatch(
        query: String,
        maxResults: Int?,
        searchBy: PosProductOptionSearchBy?,
    ): RetailerPosMatchSearchResponse {
        return brandSearchPosCatalogMatchAction.handleRequest(query, maxResults, searchBy)
    }

    fun searchProductOptionMatches(
        request: BrandProductOptionMatchSearchRequest,
    ): BrandProductOptionMatchSearchResponse {
        return brandProductOptionMatchesSearchAction.handleRequest(request)
    }

    fun searchProductsToImportForSalesChannelV2(
        query: String?,
        searchBy: PosProductOptionSearchBy,
        pageNumber: Long,
        pageSize: Long,
    ): SearchProductsToImportForSalesChannelV2Response {
        return productsToImportForSalesChannelV2Action.searchPosProductsToImportForSalesChannelV2(
            query = query,
            searchBy = searchBy,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }

    fun unlinkMatches(): RetailerPosUnlinkMatchesResponse {
        return unlinkMatchesAction.unlinkMatches()
    }

    fun updateBrandSettings(request: RetailerPosUpdateBrandSettingsRequest): RetailerPosUpdateBrandSettingsResponse {
        return updateBrandSettingsAction.handleRequest(request)
    }

    fun updateProductsToImportForSalesChannelV2(
        request: UpdateProductsToImportForSalesChannelV2Request,
        searchBy: PosProductOptionSearchBy,
    ): UpdateProductsToImportForSalesChannelV2Response {
        return productsToImportForSalesChannelV2Action.updateProductsToImportForSalesChannelV2(
            request = request,
            searchBy = searchBy,
        )
    }
}
