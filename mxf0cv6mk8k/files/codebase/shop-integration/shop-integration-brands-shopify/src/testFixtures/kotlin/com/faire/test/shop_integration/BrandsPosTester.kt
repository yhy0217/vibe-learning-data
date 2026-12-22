package com.faire.test.shop_integration

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.toSeedData
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.orders.events.OrderEvent
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.RequestPaginationData
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.pos.internal.GetBrandAutoCreationAndStatusSyncReleaseStatusRequest
import com.faire.retailers.pos.internal.GetShopifyProductCountRequest
import com.faire.shop_integration.BatchAssignShopifyFslSettingRequest
import com.faire.shop_integration.BatchAssignShopifyFslSettingResponse
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImportsResponse
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandMatchRequest.BrandMatch
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.BrandOrderMatchDetailsRequest
import com.faire.shop_integration.BrandOrderMatchDetailsResponse
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.BrandProductOptionMatchSearchResponse
import com.faire.shop_integration.BrandShopifyProductTagsResponse
import com.faire.shop_integration.CancelBrandCatalogImportRequest
import com.faire.shop_integration.CancelBrandOrderSyncRequest
import com.faire.shop_integration.CheckShopifyBannerDismissalResponse
import com.faire.shop_integration.DismissShopifyBannerRequest
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewRequest
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewResponse
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.GetBrandInfoResponse
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsResponse
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesRequest
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesResponse
import com.faire.shop_integration.GetBrandOnboardingInformationResponse
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.GetProductAutoCreationAndStatusSyncMigrationStageResponse
import com.faire.shop_integration.GetShopifyBrandAppReauthorizeRedirectResponse
import com.faire.shop_integration.GetShopifyImportsRequest
import com.faire.shop_integration.GetShopifyImportsResponse
import com.faire.shop_integration.GetShopifyPricesResponse
import com.faire.shop_integration.GetShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLocationsResponse
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse
import com.faire.shop_integration.PushShopifyTestOrderResponse
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosGetBrandSettingsResponse
import com.faire.shop_integration.RetailerPosItemVariationSummary
import com.faire.shop_integration.RetailerPosMatchResponse
import com.faire.shop_integration.RetailerPosMatchSearchResponse
import com.faire.shop_integration.RetailerPosRunSkuMatcherResponse
import com.faire.shop_integration.RetailerPosUnlinkMatchesResponse
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsResponse
import com.faire.shop_integration.RetryBrandCatalogImportRequest
import com.faire.shop_integration.RetryShopifySalesChannelBrandSetupJobResponse
import com.faire.shop_integration.SearchProductsToImportForSalesChannelV2Response
import com.faire.shop_integration.SearchProductsToImportResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.ShowShopifySalesChannelBannerRequest
import com.faire.shop_integration.SyncBrandOrdersRequest
import com.faire.shop_integration.UnlinkFaireBrandFromShopifySalesChannelResponse
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementRequest
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerTask
import com.faire.shop_integration.faire.order.FaireOrderEventConsumer
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.logging.LoggerExtensions.testAction
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.brands_shopify.BrandsShopifyActionDelegates
import com.faire.test.shop_integration.brands_shopify.BrandsShopifySalesChannelActionDelegates
import com.faire.test.shop_integration.clients.faire.BrandOrderEventTestHelper
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import misk.MiskCaller
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
class BrandsPosTester @AssistedInject internal constructor(
    private val clock: TestClock,
    private val fakeActionScopedMiskCaller: FakeActionScopedMiskCaller,
    private val merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory,
    private val brandsShopifyActionDelegates: BrandsShopifyActionDelegates,
    private val posLinkScoping: PosLinkScoping,
    private val brandLinkScoping: BrandLinkScoping,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
    private val transactor: Transactor,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val testTaskRunner: TestTaskRunner,
    private val salesChannelActionDelegates: BrandsShopifySalesChannelActionDelegates,
    private val faireOrderEventConsumer: FaireOrderEventConsumer,
    private val actionScope: ActionScope,
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
    jobPublisher: TestJobPublisher,
    populateDbSyncConfigs: PopulateBrandsShopifyDbSyncConfigs,
    @Assisted private val miskCaller: MiskCaller,
    @Assisted private val posIntegrationSource: PosIntegrationSource,
    @Assisted val brandToken: Token<BRAND>,
) {
    init {
        jobPublisher.runJobs(true)
        populateDbSyncConfigs.setup()
    }

    val posMerchantId: String = PosTestDefaults.MERCHANT_ID

    var posAccessToken: String = PosTestDefaults.ACCESS_TOKEN
        private set

    var posLinkToken: Token<RETAILER_POS_LINK>? = null

    var posLinkId: Id<DbPosLink>? = null

    val posCredentials: PosCredentials
        get() = transactor.callPrimaryReadOnly { session ->
            session.load(posLinkId!!).credentialsOrThrow()
        }

    fun <T> inMiskScope(code: () -> T): T {
        fakeActionScopedMiskCaller.miskCaller = miskCaller

        try {
            val requestInformation = actionScopedRequestInformationProvider.get()
            return actionScope.create(requestInformation.toSeedData()).inScope {
                inScope {
                    code()
                }
            }
        } finally {
            fakeActionScopedMiskCaller.miskCaller = null
        }
    }

    fun <T> inPosLinkScope(code: () -> T): T {
        return posLinkScoping.inTokenScopedContext(posLinkToken!!, false) {
            code()
        }
    }

    fun getShopifyClient(): FakeShopifyClient {
        return merchantScopedShopifyClientFactory.create(posLinkToken!!)
    }

    var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>? = null
        private set
        get() = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!.token
        }

    private fun <T> inScope(code: () -> T): T {
        return brandLinkScoping.inFaireBrandScope(brandToken, false) {
            code()
        }
    }

    fun <T> inBrandLinkScope(code: () -> T): T {
        return brandLinkScoping.inFaireBrandScope(brandToken, false) {
            code()
        }
    }

    val brandLinkScopePosCredentials: PosCredentials?
        get() = brandLinkScoping.posCredentials

    fun togglePushOrderSetting(pushOrders: Boolean) {
        val newSettings = getBrandSettings().copy(push_orders = pushOrders)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun updateOrderCancellationSyncPreference(orderCancellationSyncPreference: OrderCancellationSyncPreference) {
        val newSettings = getBrandSettings().copy(orderCancellationSyncPreference = orderCancellationSyncPreference)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun updatePriceConversionSettings(
        retailPriceConversionPercentage: Long,
        wholesalePriceConversionPercentage: Long,
        requestTransformer: (RetailerPosUpdateBrandSettingsRequest) -> RetailerPosUpdateBrandSettingsRequest = { it },
    ) {
        val newSettings = getBrandSettings().copy(
            retail_price_conversion_setting = PriceConversionSetting(
                percentage = retailPriceConversionPercentage,
            ),
            wholesale_price_conversion_setting = PriceConversionSetting(
                percentage = wholesalePriceConversionPercentage,
            ),
        )
        val request = requestTransformer(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
        directlyCallBrandUpdateSettingsAction(request)
    }

    fun toggleInventorySyncSetting(syncInventory: Boolean) {
        val newSettings = getBrandSettings().copy(inventory_sync = syncInventory)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun toggleIncludeInactiveLocationInventorySetting(includeInactiveLocationInventory: Boolean) {
        val newSettings = getBrandSettings().copy(include_inactive_location_inventory = includeInactiveLocationInventory)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun forceUnlinkPosLink(): Token<RETAILER_POS_LINK> {
        logger.testAction { "Force unlinking POS" }

        val posLinkToken = unlinkPos()

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            dbPosLink.forceUnlink(clock.currentInstant())
            session.save(dbPosLink)
        }

        return posLinkToken
    }

    fun unlinkPos(): Token<RETAILER_POS_LINK> {
        logger.testAction { "Unlinking POS" }

        val token = inScope {
            val linkToken = brandLinkScoping.posLinkToken
            posLinkLifecycleManager.unlink(linkToken, UnlinkReason.UNLINKED_BY_USER, revokePosAccessToken = true)
            linkToken
        }

        posLinkToken = token
        return token
    }

    fun getBrandLinkEntityId(): Id<out DbEntity> = getBrandLinkId()

    internal fun getBrandLinkId(): Id<DbBrandLink> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, brandLinkToken!!).id
        }
    }

    fun getBrandSettings(): RetailerPosBrandLinkSettings {
        val response = directlyCallGetBrandSettingsAction()
        return response.settings!!
    }

    private fun directlyCallGetBrandSettingsAction(): RetailerPosGetBrandSettingsResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandSettings()
        }
    }

    fun updateBrandSettings(
        request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosBrandLinkSettings {
        val response = directlyCallBrandUpdateSettingsAction(request)
        return response.settings!!
    }

    fun updateBrandSettings(
        settingsTransformer: (RetailerPosBrandLinkSettings) -> RetailerPosBrandLinkSettings,
    ): RetailerPosBrandLinkSettings {
        val currentSettings = getBrandSettings()
        val newSettings = settingsTransformer(currentSettings)
        val request = RetailerPosUpdateBrandSettingsRequest(settings = newSettings)
        val response = directlyCallBrandUpdateSettingsAction(request)
        return response.settings!!
    }

    // Enables ONLY the given content sync fields via the per-field write path (master flag keeps the
    // legacy path working when the toggle is off). Callers enable just the field(s) they exercise so
    // the per-field gate is verified rather than masked by enabling everything.
    fun enableContentSyncFields(
        pushNames: Boolean = false,
        pushDescriptions: Boolean = false,
        pushImages: Boolean = false,
        pushSku: Boolean = false,
        pushUpc: Boolean = false,
        pushHarmonizedSystemCode: Boolean = false,
        pushWeight: Boolean = false,
        pushCountryOfOrigin: Boolean = false,
    ) {
        updateBrandSettings { settings ->
            settings.copy(
                contentSync = true,
                contentSyncFieldSettings = RetailerPosBrandLinkSettings.ContentSyncFieldSettings(
                    pushNames = pushNames,
                    pushDescriptions = pushDescriptions,
                    pushImages = pushImages,
                    pushSku = pushSku,
                    pushUpc = pushUpc,
                    pushHarmonizedSystemCode = pushHarmonizedSystemCode,
                    pushWeight = pushWeight,
                    pushCountryOfOrigin = pushCountryOfOrigin,
                ),
            )
        }
    }

    // Enables every content sync field. Prefer this over enableContentSyncFields(all = true) so tests that
    // want the full set stay correct as new fields are added.
    fun enableAllContentSyncFields() {
        enableContentSyncFields(
            pushNames = true,
            pushDescriptions = true,
            pushImages = true,
            pushSku = true,
            pushUpc = true,
            pushHarmonizedSystemCode = true,
            pushWeight = true,
            pushCountryOfOrigin = true,
        )
    }

    // Disables content sync entirely (master off + every field off).
    fun disableContentSync() {
        updateBrandSettings { settings ->
            settings.copy(
                contentSync = false,
                contentSyncFieldSettings = RetailerPosBrandLinkSettings.ContentSyncFieldSettings(
                    pushNames = false,
                    pushDescriptions = false,
                    pushImages = false,
                    pushSku = false,
                    pushUpc = false,
                    pushHarmonizedSystemCode = false,
                    pushWeight = false,
                    pushCountryOfOrigin = false,
                ),
            )
        }
    }

    private fun directlyCallBrandUpdateSettingsAction(
        request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosUpdateBrandSettingsResponse {
        return inScope {
            brandsShopifyActionDelegates.updateBrandSettings(request)
        }
    }

    fun getReauthorizeRedirect(): GetShopifyBrandAppReauthorizeRedirectResponse {
        return inScope {
            brandsShopifyActionDelegates.getShopifyBrandAppReauthorizeRedirect()
        }
    }

    fun directlyCallRunSkuMatcherAction(): RetailerPosRunSkuMatcherResponse {
        return inScope {
            brandsShopifyActionDelegates.autoMatchBySku()
        }
    }

    fun getBrandOrderMatchDetails(
        brandOrderTokens: List<String>,
    ): Map<String, BrandOrderMatchDetail> {
        val response = directlyCallGetBrandOrderMatchDetailsAction(
            BrandOrderMatchDetailsRequest(
                brand_order_tokens = brandOrderTokens,
            ),
        )
        return response.brand_order_match_details_map
    }

    private fun directlyCallGetBrandOrderMatchDetailsAction(
        request: BrandOrderMatchDetailsRequest,
    ): BrandOrderMatchDetailsResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandOrderMatchDetails(request)
        }
    }

    fun cancelBrandOrderSync(
        vararg brandOrderTokenPairs: Pair<Token<BRAND_ORDER>, BrandOrderMatchDetail.SyncState>,
    ): Map<String, BrandOrderMatchDetail> {
        return inScope {
            brandsShopifyActionDelegates.cancelBrandOrderSync(
                CancelBrandOrderSyncRequest(
                    brand_order_tokens_map = brandOrderTokenPairs.associate { it.first.id to it.second },
                ),
            )
        }.brand_order_match_details_map
    }

    fun requestManualSync(vararg orderTokens: String): Map<String, BrandOrderMatchDetail> {
        val result = syncBrandOrderAction(SyncBrandOrdersRequest(orderTokens.asList()))
        assertThat(result.keys).containsExactlyInAnyOrder(*orderTokens)
        return result
    }

    private fun syncBrandOrderAction(
        request: SyncBrandOrdersRequest,
    ): Map<String, BrandOrderMatchDetail> {
        val response = inScope {
            brandsShopifyActionDelegates.syncBrandOrders(request)
        }

        return response.brand_order_match_details_map
    }

    fun runFaireBrandPullTasks() {
        logger.testAction { "Pulling from Faire for Brands" }
        testTaskRunner.runTask<FaireBrandOrderPullerTask>()
    }

    fun runShopifyProductPullTasks() {
        logger.testAction { "Synchronising from Shopify for brand products" }
        testTaskRunner.runTask<ShopifyProductDeleterTask>()

        // need locations before you can pull product prices and inventory
        testTaskRunner.runTask<ShopifyLocationPullerTask>()
        testTaskRunner.runTask<ShopifyProductPullerTask>()
    }

    // TODO(FD-253002): move all usages to toggleAutomaticProductMatching
    @Deprecated("Use toggleAutomaticProductMatching instead")
    fun toggleAutomaticSkuMatching(automaticSkuMatching: Boolean) {
        val newSettings = getBrandSettings().copy(automatic_sku_matching = automaticSkuMatching)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun toggleAutomaticProductMatching(automaticProductMatching: Boolean) {
        toggleAutomaticSkuMatching(automaticProductMatching)
    }

    fun togglePushPrices(pushPrices: Boolean) {
        val newSettings = getBrandSettings().copy(pushPrices = pushPrices)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    fun toggleContentSync(contentSync: Boolean) {
        val currentSettings = getBrandSettings()
        val newSettings = currentSettings.copy(
            contentSync = contentSync,
            contentSyncFieldSettings = null,
        )
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    /**
     * Toggles content sync on a per-field basis directly on the BrandLink.
     *
     * Pass `disableUnsetFields = true` to first disable every content sync field, so only the fields
     * explicitly set to `true` here end up enabled. A field left `null` is untouched.
     */
    fun updateContentSyncSettings(
        disableUnsetFields: Boolean = false,
        syncNames: Boolean? = null,
        syncDescriptions: Boolean? = null,
        syncImages: Boolean? = null,
        syncSku: Boolean? = null,
        syncUpc: Boolean? = null,
        syncHarmonizedSystemCode: Boolean? = null,
        syncWeight: Boolean? = null,
        syncCountryOfOrigin: Boolean? = null,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            if (disableUnsetFields) dbBrandLink.disableContentSync()

            val now = clock.currentInstant()
            if (syncNames == true) dbBrandLink.enablePushNames(now)
            if (syncDescriptions == true) dbBrandLink.enablePushDescriptions(now)
            if (syncImages == true) dbBrandLink.enablePushImages(now)
            if (syncSku == true) dbBrandLink.enablePushSku(now)
            if (syncUpc == true) dbBrandLink.enablePushUpc(now)
            if (syncHarmonizedSystemCode == true) dbBrandLink.enablePushHarmonizedSystemCode(now)
            if (syncWeight == true) dbBrandLink.enablePushWeight(now)
            if (syncCountryOfOrigin == true) dbBrandLink.enablePushCountryOfOrigin(now)

            if (dbBrandLink.anyContentSyncFieldEnabled) dbBrandLink.enableContentSyncMaster(now)

            session.update(dbBrandLink)
        }
    }

    fun setImportProductsToFaireAs(importProductsToFaireAs: BrandCatalogImport.ProductCreationLifecycleState) {
        val newSettings = getBrandSettings().copy(importProductsToFaireAs = importProductsToFaireAs)
        directlyCallBrandUpdateSettingsAction(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
    }

    private fun directlyCallMatchAction(request: BrandMatchRequest): RetailerPosMatchResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.matchProductOptions(request)
        }
    }

    fun matchSingle(
        productOptionToken: Token<PRODUCT_OPTION>,
        externalOptionId: String?,
        matchStatus: BrandMatch.ManualMatchStatus = BrandMatch.ManualMatchStatus.MATCHED,
        releaseConflictingMatches: Boolean = false,
        allowCrossProductMatch: Boolean = false,
    ) {
        if (allowCrossProductMatch && matchStatus == BrandMatch.ManualMatchStatus.MATCHED && externalOptionId != null) {
            seedMatchWithoutConflictCheck(productOptionToken, externalOptionId)
            return
        }
        if (releaseConflictingMatches && matchStatus == BrandMatch.ManualMatchStatus.MATCHED && externalOptionId != null) {
            releaseMatchesOfOtherFaireProducts(productOptionToken, externalOptionId)
        }
        val request = BrandMatchRequest(
            matches = listOf(
                BrandMatch(
                    faire_option_token = productOptionToken.toString(),
                    pos_option_external_id = externalOptionId,
                    match_status = matchStatus,
                ),
            ),
        )
        directlyCallMatchAction(request)
    }

    private fun seedMatchWithoutConflictCheck(
        productOptionToken: Token<PRODUCT_OPTION>,
        externalOptionId: String,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken!!)
            brandProductOptionMatcher.createOrUpdateMatches(
                session = session,
                dbBrandLink = dbBrandLink,
                dbOptionPairs = listOf(
                    FaireBrandProductOptionQueries.findByToken(session, productOptionToken) to
                        PosProductOptionQueries.singleByExternalId(session, dbBrandLink.pos_link.id, externalOptionId),
                ),
                matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.Simple(BrandMatchSource.MANUAL),
            )
        }
    }

    private fun releaseMatchesOfOtherFaireProducts(
        productOptionToken: Token<PRODUCT_OPTION>,
        externalOptionId: String,
    ) {
        val conflictingOptionTokens = transactor.callPrimaryReadOnly { session ->
            val productToken = FaireBrandProductOptionQueries.findByToken(session, productOptionToken).productToken
            BrandProductOptionMatchQueries
                .findAllMatchedByPosOptionExternalId(session, getBrandLinkId(), listOf(externalOptionId))
                .asSequence()
                .map { it.faire_product_option }
                .filter { it.productToken != productToken }
                .map { it.token }
                .toList()
        }
        for (conflictingOptionToken in conflictingOptionTokens) {
            matchSingle(
                productOptionToken = conflictingOptionToken,
                externalOptionId = null,
                matchStatus = BrandMatch.ManualMatchStatus.UNMATCHED,
            )
        }
    }

    fun matchMultiple(optionTokensToExternalOptionIds: List<Pair<Token<PRODUCT_OPTION>, String>>) {
        val request = BrandMatchRequest(
            matches = optionTokensToExternalOptionIds.map { (productOptionToken, externalOptionId) ->
                BrandMatch(
                    faire_option_token = productOptionToken.toString(),
                    pos_option_external_id = externalOptionId,
                    match_status = BrandMatch.ManualMatchStatus.MATCHED,
                )
            },
        )
        directlyCallMatchAction(request)
    }

    fun directlyCallUnlinkMatchesAction(): RetailerPosUnlinkMatchesResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.unlinkMatches()
        }
    }

    fun directlyCallSearchPosCatalogMatchAction(
        query: String,
        maxResults: Int? = null,
        searchBy: PosProductOptionSearchBy? = null,
    ): RetailerPosMatchSearchResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.searchPosCatalogMatch(query, maxResults, searchBy)
        }
    }

    fun searchPosProducts(
        query: String? = null,
        searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
        pageNumber: Long = 1,
        pageSize: Long = 10,
    ): SearchProductsToImportResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.searchProductsToImport(
                query = query,
                searchBy = searchBy,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
        }
    }

    fun searchPosProductsForSalesChannelV2(
        query: String? = null,
        searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
        pageNumber: Long = 1,
        pageSize: Long = 10,
    ): SearchProductsToImportForSalesChannelV2Response {
        return inMiskScope {
            brandsShopifyActionDelegates.searchProductsToImportForSalesChannelV2(
                query = query,
                searchBy = searchBy,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
        }
    }

    fun updateProductsToImportForSalesChannelV2(
        request: UpdateProductsToImportForSalesChannelV2Request,
        searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
    ) {
        inMiskScope {
            brandsShopifyActionDelegates.updateProductsToImportForSalesChannelV2(
                request = request,
                searchBy = searchBy,
            )
        }
    }

    fun searchPosItems(query: String, searchBy: PosProductOptionSearchBy? = null): List<RetailerPosItemVariationSummary> {
        val response = directlyCallSearchPosCatalogMatchAction(query = query, searchBy = searchBy)
        return response.pos_item_variations
    }

    fun searchProductOptionMatches(
        query: String? = null,
        state: StateCategory? = null,
        brandOrderToken: String? = null,
        paginationData: RequestPaginationData? = null,
        includeDeletedOptions: Boolean = false,
        includeIgnoredInUnlinkedOptions: Boolean? = null,
    ): BrandProductOptionMatchSearchResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.searchProductOptionMatches(
                BrandProductOptionMatchSearchRequest(
                    query = query,
                    state = state,
                    brandOrderToken = brandOrderToken,
                    paginationData = paginationData,
                    includeDeletedOptions = includeDeletedOptions,
                    includeIgnoredInUnlinkedOptions = includeIgnoredInUnlinkedOptions,
                ),
            )
        }
    }

    fun getSummary(): BrandLinkSummary {
        return inMiskScope {
            brandsShopifyActionDelegates.getBrandSummary().summary!!
        }
    }

    private fun directlyCallPushShopifyTestOrderAction(): PushShopifyTestOrderResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.pushShopifyTestOrder()
        }
    }

    fun pushShopifyTestOrder(): PushShopifyTestOrderResponse {
        return directlyCallPushShopifyTestOrderAction()
    }

    fun createBrandCatalogImport(brandCatalogImport: BrandCatalogImport): BrandCatalogImport {
        return directlyCallCreateBrandCatalogImportAction(brandCatalogImport)
    }

    private fun directlyCallCreateBrandCatalogImportAction(
        brandCatalogImport: BrandCatalogImport,
    ): BrandCatalogImport {
        return inMiskScope {
            if (posIntegrationSource == SHOPIFY_SALES_CHANNEL_BRAND) {
                brandsShopifyActionDelegates.createBrandCatalogImportForShopifySalesChannel(brandCatalogImport)
            } else {
                brandsShopifyActionDelegates.createBrandCatalogImport(brandCatalogImport, Token.generate())
            }
        }
    }

    fun getBrandCatalogImports(maxResults: Int? = null): List<BrandCatalogImport> {
        val response = directlyCallGetBrandCatalogImportsAction(maxResults)
        return response.brand_catalog_imports
    }

    private fun directlyCallGetBrandCatalogImportsAction(maxResults: Int? = null): BrandCatalogImportsResponse {
        return inMiskScope {
            if (maxResults != null) {
                brandsShopifyActionDelegates.getBrandCatalogImports(maxResults)
            } else {
                brandsShopifyActionDelegates.getBrandCatalogImports()
            }
        }
    }

    fun getShopifyProductTags(): BrandShopifyProductTagsResponse {
        return directlyCallGetShopifyProductTagsAction()
    }

    private fun directlyCallGetShopifyProductTagsAction(): BrandShopifyProductTagsResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getShopifyProductTags()
        }
    }

    fun getShopifyImports(
        token: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        pageSize: Long,
        pageNumber: Long,
    ): GetShopifyImportsResponse {
        return directlyCallGetShopifyImportsAction(
            request = GetShopifyImportsRequest(
                import_token = token.id,
                pagination_data = RequestPaginationData(
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                ),
            ),
        )
    }

    fun directlyCallGetShopifyImportsAction(
        request: GetShopifyImportsRequest,
    ): GetShopifyImportsResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getShopifyImports(request)
        }
    }

    fun cancelBrandCatalogImport(token: Token<FAIRE_SYNC_CATALOG_IMPORT>): BrandCatalogImport {
        return directlyCallCancelBrandCatalogImportAction(CancelBrandCatalogImportRequest(token.id))
    }

    fun directlyCallCancelBrandCatalogImportAction(
        request: CancelBrandCatalogImportRequest,
    ): BrandCatalogImport {
        return inMiskScope {
            brandsShopifyActionDelegates.cancelBrandCatalogImport(request)
        }
    }

    fun retryBrandCatalogImport(token: Token<FAIRE_SYNC_CATALOG_IMPORT>): BrandCatalogImport {
        return directlyCallRetryBrandCatalogImportAction(RetryBrandCatalogImportRequest(token.id))
    }

    fun directlyCallRetryBrandCatalogImportAction(
        request: RetryBrandCatalogImportRequest,
    ): BrandCatalogImport {
        return inMiskScope {
            brandsShopifyActionDelegates.retryBrandCatalogImport(request)
        }
    }

    fun getMissingRequiredInfoPosProductIds(bannerType: ShopifySalesChannelBannerType): List<String> {
        return inScope {
            salesChannelActionDelegates.getMissingRequiredInfoPosProductExternalIds(bannerType).posProductExternalIds
        }
    }

    fun getPosProductCountSummary(): GetPosProductCountSummaryResponse {
        return inScope {
            salesChannelActionDelegates.getPosProductCountSummary()
        }
    }

    fun getBrandOnboardingInformation(): GetBrandOnboardingInformationResponse {
        return inScope {
            salesChannelActionDelegates.getBrandOnboardingInformation()
        }
    }

    fun dismissShopifySalesChannelBanner(dismissedAt: Long?, bannerType: ShopifySalesChannelBannerType?) {
        inScope {
            salesChannelActionDelegates.dismissShopifySalesChannelBanner(
                DismissShopifyBannerRequest(dismissedAt = dismissedAt, bannerType = bannerType),
            )
        }
    }

    fun checkShopifyBannerDismissal(bannerType: ShopifySalesChannelBannerType): CheckShopifyBannerDismissalResponse {
        return inScope {
            salesChannelActionDelegates.checkShopifyBannerDismissal(bannerType)
        }
    }

    fun showShopifySalesChannelBanner(bannerType: ShopifySalesChannelBannerType): Boolean {
        return inScope {
            salesChannelActionDelegates.showBannerForShopifySalesChannel(
                ShowShopifySalesChannelBannerRequest(bannerType = bannerType),
            ).showBanner!!
        }
    }

    fun getShopifySalesChannelBanners(): List<ShopifySalesChannelBannerType> {
        return inScope {
            salesChannelActionDelegates.getShopifySalesChannelBanners().banners
        }
    }

    fun getBrandInfo(): GetBrandInfoResponse {
        return inScope {
            salesChannelActionDelegates.getBrandInfo()
        }
    }

    fun getPosLocations(activeOnly: Boolean? = null): PosLocationsResponse {
        return inScope {
            brandsShopifyActionDelegates.getPosLocations(activeOnly)
        }
    }

    fun getBrandSourceOfTruthPrice(): GetBrandSourceOfTruthPriceResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandSourceOfTruthPrice()
        }
    }

    fun getBrandMatchedPosProductOptionPriceCurrencies(
        faireProductOptionTokens: List<String>,
    ): GetBrandMatchedPosProductOptionPriceCurrenciesResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandMatchedPosProductOptionPriceCurrencies(
                GetBrandMatchedPosProductOptionPriceCurrenciesRequest(
                    faireProductOptionTokens = faireProductOptionTokens,
                ),
            )
        }
    }

    fun getBrandMatchedPosProductOptionDetails(
        faireProductOptionTokens: List<String>,
    ): GetBrandMatchedPosProductOptionDetailsResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandMatchedPosProductOptionDetails(
                GetBrandMatchedPosProductOptionDetailsRequest(
                    faireProductOptionTokens = faireProductOptionTokens,
                ),
            )
        }
    }

    fun getBrandAutoCreationAndStatusSyncReleaseStatus(): GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return inScope {
            brandsShopifyActionDelegates.getBrandAutoCreationAndStatusSyncReleaseStatus()
        }
    }

    fun getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal():
        GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal()
        }
    }

    fun getProductAutoCreationAndStatusSyncMigrationStage(): GetProductAutoCreationAndStatusSyncMigrationStageResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getProductAutoCreationAndStatusSyncMigrationStage()
        }
    }

    fun completeBrandProductAutoCreationAndStatusSyncMigrationStage(
        request: ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest,
    ): ProductAutoCreationAndStatusSyncCompleteMigrationStageResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.completeBrandProductAutoCreationAndStatusSyncMigrationStage(request)
        }
    }

    fun getAllProductOptionPriceSyncPreview(
        query: String? = null,
        pageNumber: Long = 1L,
        pageSize: Long = 20L,
        linkedStatus: GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter =
            GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        preserveCustomMarginOnFaire: Boolean = false,
        retailPricePercentage: Long? = null,
        wholesalePricePercentage: Long? = null,
        priceSyncPreferenceSelection: PriceSyncPreferenceSelection? = null,
    ): GetAllProductOptionPriceSyncPreviewResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getAllProductOptionPriceSyncPreview(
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
    }

    fun getShopifyPrices(productId: Token<PRODUCT>): GetShopifyPricesResponse {
        return inMiskScope {
            brandsShopifyActionDelegates.getShopifyPrices(productId)
        }
    }

    fun publishFaireOrderEvent(brandOrder: InternalBrandOrder) {
        val brandOrderEvent = BrandOrderEventTestHelper.createOrderEventForBrand(brandOrder, brandToken)
        val orderEvent = when (brandOrder.state) {
            BrandOrder.State.NEW,
            BrandOrder.State.BRAND_CONTACTED,
            BrandOrder.State.WAITING_ON_REVIEW,
            -> OrderEvent.Builder().brandOrderSubmitted(brandOrderEvent).build()
            BrandOrder.State.PROCESSING -> OrderEvent.Builder().brandOrderProcessing(brandOrderEvent).build()
            BrandOrder.State.SHIPPED -> OrderEvent.Builder().brandOrderShipped(brandOrderEvent).build()
            BrandOrder.State.DELIVERED -> OrderEvent.Builder().brandOrderDelivered(brandOrderEvent).build()
            BrandOrder.State.CANCELED -> OrderEvent.Builder().brandOrderCanceled(brandOrderEvent).build()
            BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
            BrandOrder.State.BACKORDERED,
            BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION,
            BrandOrder.State.WAITING_ON_RELEASE,
            BrandOrder.State.SHIPPED_WAITING_ON_CARRIER_DATA,
            null,
            -> null
        }
        if (orderEvent != null) {
            faireOrderEventConsumer.handle(orderEvent)
        }
    }

    fun publishFaireOrderEditedEvent(brandOrder: InternalBrandOrder) {
        val brandOrderEvent = BrandOrderEventTestHelper.createOrderEventForBrand(brandOrder, brandToken)
        val orderEvent = OrderEvent.Builder().brandOrderEdited(brandOrderEvent).build()
        faireOrderEventConsumer.handle(orderEvent)
    }

    fun publishFaireOrderIssueReportApprovedEvent(brandOrder: InternalBrandOrder) {
        val brandOrderEvent = BrandOrderEventTestHelper.createOrderEventForBrand(brandOrder, brandToken)
        val orderEvent = OrderEvent.Builder().brandOrderIssueReportApproved(brandOrderEvent).build()
        faireOrderEventConsumer.handle(orderEvent)
    }

    fun publishFaireOrderSplitEvent(brandOrder: InternalBrandOrder, splitOrder: Token<BRAND_ORDER>) {
        val brandOrderEvent = BrandOrderEventTestHelper.createOrderEventForBrand(brandOrder, brandToken, splitOrder)
        val orderEvent = OrderEvent.Builder().brandOrderSplit(brandOrderEvent).build()
        faireOrderEventConsumer.handle(orderEvent)
    }

    fun unlinkShopifySalesChannel(): UnlinkFaireBrandFromShopifySalesChannelResponse {
        return inScope {
            salesChannelActionDelegates.unlinkFaireBrandFromShopifySalesChannel()
        }
    }

    fun retryShopifySalesChannelBrandSetupJob(): RetryShopifySalesChannelBrandSetupJobResponse {
        return inScope {
            salesChannelActionDelegates.retryShopifySalesChannelBrandSetupJob()
        }
    }

    fun getShopifyProductCount(brandToken: String? = this.brandToken.id): Long? {
        return inScope {
            brandsShopifyActionDelegates.getShopifyProductCount(
                GetShopifyProductCountRequest(brandToken = brandToken),
            ).productCount
        }
    }

    fun getShopifyProductAutoCreationAndStatusSyncReleaseStatus(brandToken: String? = this.brandToken.id):
        GetBrandAutoCreationAndStatusSyncReleaseStatusResponse {
        return brandsShopifyActionDelegates.getShopifyProductAutoCreationAndStatusSyncReleaseStatus(
            GetBrandAutoCreationAndStatusSyncReleaseStatusRequest(
                brandToken = brandToken,
            ),
        )
    }

    fun setAccessToken(accessToken: String) {
        posAccessToken = accessToken
    }

    fun completeIntegrationOnboarding() {
        updateBrandSettings { it }
    }

    fun resetIntegrationOnboardingStage() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken!!)
            dbBrandLink!!.resetIntegrationOnboardingStage()
            session.save(dbBrandLink)
        }
    }

    fun updateShopifyWidgetAppProxyEnablement(enabled: Boolean?): UpdateShopifyWidgetAppProxyEnablementResponse {
        return inScope {
            brandsShopifyActionDelegates.updateShopifyWidgetAppProxyEnablement(
                request = UpdateShopifyWidgetAppProxyEnablementRequest(enabled = enabled),
                brandToken = brandToken,
            )
        }
    }

    fun getShopifyWidgetAppProxyEnablement(): GetShopifyWidgetAppProxyEnablementResponse {
        return inScope {
            brandsShopifyActionDelegates.getShopifyWidgetAppProxyEnablement(brandToken)
        }
    }

    fun batchAssignFslSettings(
        request: BatchAssignShopifyFslSettingRequest,
    ): BatchAssignShopifyFslSettingResponse {
        return inScope {
            brandsShopifyActionDelegates.batchAssignFslSettings(request)
        }
    }

    interface AssistedInjectionFactory {
        fun create(
            miskCaller: MiskCaller,
            posIntegrationSource: PosIntegrationSource,
            brandToken: Token<BRAND>,
        ): BrandsPosTester
    }
}
