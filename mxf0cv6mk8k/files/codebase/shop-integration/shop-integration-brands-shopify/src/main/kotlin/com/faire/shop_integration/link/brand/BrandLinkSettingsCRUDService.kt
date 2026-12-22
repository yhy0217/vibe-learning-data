package com.faire.shop_integration.link.brand

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014
import com.faire.shipments.shipping_profile.isGuaranteedShipping
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.INAPPLICABLE
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.RETAIL
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.WHOLESALE
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PosLocationInventorySyncMode.ACTIVE_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_DEFAULT_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PREFERENCE_SELECTION_UNKNOWN
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod.CASE
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod.MIXED
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod.SELLING_METHOD_UNKNOWN
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod.UNIT
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.exception.FulfillmentSyncException
import com.faire.shop_integration.faire.brand.catalog.ImportQuantityLimits
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJob
import com.faire.shop_integration.faire.shipments.FaireBrandShippingZoneQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.MIRROR_POS
import com.faire.shop_integration.link.brand.preorder_sync.PreorderClassificationSettings
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingsPersistor
import com.faire.shop_integration.link.brand.preorder_sync.RefreshBrandPreorderStatusesJob
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJob
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager.Companion.SETTINGS_STATES
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJob
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PREFERENCES)

@Singleton
internal class BrandLinkSettingsCRUDService @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val clock: Clock,
    private val gson: Gson,
    private val brandLinkShopifyPerformanceTrackingFactory: DbBrandLinkShopifyPerformanceTrackingSetting.Factory,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val preorderSyncSettingsPersistor: PreorderSyncSettingsPersistor,
    private val brandLinkSettingsResponseBuilder: BrandLinkSettingsResponseBuilder,
) {
    fun getBrandSettings(brandLinkId: Id<DbBrandLink>): RetailerPosBrandLinkSettings {
        return transactor.callPrimaryReadOnly { session ->
            brandLinkSettingsResponseBuilder.build(session, session.load(brandLinkId))
        }
    }

    fun updateBrandSettings(
        newSettings: RetailerPosBrandLinkSettings,
        brandLinkId: Id<DbBrandLink>,
        pushAllPrices: Boolean,
    ): RetailerPosBrandLinkSettings {
        var preorderSyncTransition: PreorderSyncTransition? = null
        val updatedSettings = transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            if (dbBrandLink.pos_link.linkState !in SETTINGS_STATES) {
                throw BadRequestException(
                    "Can't update settings for token=${dbBrandLink.pos_link.token} in state=${dbBrandLink.pos_link.linkState}",
                )
            }

            // Track if we need to trigger inventory or price resyncs
            var shouldTriggerInventoryResync = false
            var shouldTriggerPriceResync = pushAllPrices
            var shouldTriggerOutOfStockPolicyPush = false
            var shouldTriggerPreorderClassificationRefresh = false
            var shouldTriggerSellingPlanGroupPull = false

            if (newSettings.push_orders != null && dbBrandLink.push_orders != newSettings.push_orders) {
                togglePushOrderSetting(session, dbBrandLink, newSettings.push_orders!!)
            }

            if (newSettings.orderCancellationSyncPreference != null
                && dbBrandLink.orderCancellationSyncPreference != newSettings.orderCancellationSyncPreference
            ) {
                updateOrderCancellationSyncPreference(session, dbBrandLink, newSettings.orderCancellationSyncPreference!!)
            }

            val newFulfillmentSyncPreference = newSettings.fulfillmentSyncPreference
            if (newFulfillmentSyncPreference != null
                && dbBrandLink.fulfillmentSyncPreference != newFulfillmentSyncPreference
            ) {
                validateFulfillmentSyncPreference(session, dbBrandLink.faire_brand.token, newFulfillmentSyncPreference)
                dbBrandLink.updateFulfillmentSyncPreference(newFulfillmentSyncPreference)
            }

            if (newSettings.inventory_sync != null && dbBrandLink.inventory_sync_enabled != newSettings.inventory_sync) {
                shouldTriggerInventoryResync = toggleInventorySyncSetting(session, dbBrandLink, newSettings.inventory_sync!!)
            }

            if (newSettings.pushPrices != null && dbBrandLink.pushPrices != newSettings.pushPrices) {
                togglePushPricesSetting(session, dbBrandLink, newSettings.pushPrices!!)
            }

            if (newSettings.automaticProductMatching != null
                && dbBrandLink.automaticProductMatching != newSettings.automaticProductMatching
            ) {
                toggleAutomaticProductMatchingSetting(session, dbBrandLink, newSettings.automaticProductMatching!!)
            }

            if (newSettings.deduct_tester_inventory != null) {
                dbBrandLink.deduct_tester_inventory = newSettings.deduct_tester_inventory!!
            }

            if (newSettings.shopify_settings != null) {
                if (dbBrandLink.pos_link.posType != RetailerPosType.SHOPIFY) {
                    throw BadRequestException("Cannot toggle Shopify settings for ${dbBrandLink.pos_link.posType} type pos link")
                }
                updateShopifySettings(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    newShopifySettings = newSettings.shopify_settings!!,
                )
            }

            val newPreorderSyncSettings = newSettings.preorderSyncSettings
            if (newPreorderSyncSettings != null) {
                if (dbBrandLink.pos_link.posType != RetailerPosType.SHOPIFY) {
                    throw badRequest(
                        "preorderSyncSettings is only supported for Shopify stores",
                        fieldName = "preorderSyncSettings",
                    )
                }
                if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117)) {
                    throw badRequest(
                        "Preorder sync preferences are not available for this brand",
                        fieldName = "preorderSyncSettings",
                    )
                }
                val classificationSettingsBefore = PreorderClassificationSettings.read(session, dbBrandLink.id)
                preorderSyncSettingsPersistor.save(session, dbBrandLink, newPreorderSyncSettings)
                val classificationSettingsAfter = PreorderClassificationSettings.read(session, dbBrandLink.id)
                shouldTriggerPreorderClassificationRefresh =
                    PreorderClassificationSettings.shouldRefreshPreorderClassifications(
                        before = classificationSettingsBefore,
                        after = classificationSettingsAfter,
                    )
                shouldTriggerSellingPlanGroupPull =
                    PreorderClassificationSettings.shouldPullAllSellingPlanGroups(
                        before = classificationSettingsBefore,
                        after = classificationSettingsAfter,
                    )
                val wasPreorderSyncEnabled = classificationSettingsBefore?.classifiesPreorders == true
                val isPreorderSyncEnabled = classificationSettingsAfter?.classifiesPreorders == true
                if (wasPreorderSyncEnabled != isPreorderSyncEnabled) {
                    preorderSyncTransition = PreorderSyncTransition(
                        brandName = dbBrandLink.faire_brand.name,
                        brandToken = dbBrandLink.faire_brand.token,
                        enabled = isPreorderSyncEnabled,
                        signalSources = newPreorderSyncSettings.preorderSignalSources
                            .asSequence()
                            .mapNotNull { it.source?.name }
                            .distinct()
                            .sorted()
                            .joinToString(", ")
                            .ifEmpty { "NONE" },
                    )
                }
            }

            val dbPriceConversionSetting = dbBrandLink.price_conversion_settings
            val oldPriceConversionSettingData = dbPriceConversionSetting.toDataObject()
            if (newSettings.retail_price_conversion_setting?.percentage != null) {
                if (newSettings.retail_price_conversion_setting?.percentage!! <= 0) {
                    throw BadRequestException("Retail price percentage must be greater than 0")
                }
                dbPriceConversionSetting.retail_price_percentage =
                    newSettings.retail_price_conversion_setting!!.percentage!!
            }
            if (newSettings.wholesale_price_conversion_setting?.percentage != null) {
                if (newSettings.wholesale_price_conversion_setting?.percentage!! <= 0) {
                    throw BadRequestException("Wholesale price percentage must be greater than 0")
                }
                dbPriceConversionSetting.wholesale_price_percentage =
                    newSettings.wholesale_price_conversion_setting!!.percentage!!
            }
            if (!dbPriceConversionSetting.isRetailPriceSourceOfTruth() &&
                !dbPriceConversionSetting.isWholesalePriceSourceOfTruth()
            ) {
                throw BadRequestException("One of retail or wholesale price percentage must equal 100")
            }

            if (newSettings.defaultCaseSize != null) {
                dbBrandLink.defaultCaseSize = newSettings.defaultCaseSize!!
            }
            dbBrandLink.defaultMinOrderQuantity = resolveDefaultMinOrderQuantity(
                brandToken = dbBrandLink.faire_brand.token,
                defaultCaseSize = dbBrandLink.defaultCaseSize,
                currentDefaultMinOrderQuantity = dbBrandLink.defaultMinOrderQuantity,
                newDefaultMinOrderQuantity = newSettings.defaultMinOrderQuantity,
            )

            dbBrandLink.setOrderTags(gson, newSettings.order_tags)

            if (newSettings.importProductsToFaireAs != null) {
                dbBrandLink.importProductsToFaireAs = newSettings.importProductsToFaireAs
            }

            if (newSettings.untrackedInventoryHandling != null) {
                val untrackedInventoryHandlingUpdated = updateUntrackedInventoryHandling(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    newUntrackedInventoryHandling = newSettings.untrackedInventoryHandling!!,
                )
                shouldTriggerInventoryResync = shouldTriggerInventoryResync || untrackedInventoryHandlingUpdated
            }

            if (newSettings.outOfStockPolicySync != null) {
                if (newSettings.outOfStockPolicySync!!) {
                    shouldTriggerOutOfStockPolicyPush = !dbBrandLink.outOfStockPolicySync
                    dbBrandLink.enableOutOfStockPolicySync(clock.currentInstant())
                } else {
                    dbBrandLink.disableOutOfStockPolicySync()
                }
            }

            if (newSettings.sellingMethod != null) {
                val newSellingMethod = when (newSettings.sellingMethod!!) {
                    UNIT -> DbBrandLink.ShopifySellingMethod.UNIT
                    CASE -> DbBrandLink.ShopifySellingMethod.CASE
                    MIXED -> DbBrandLink.ShopifySellingMethod.MIXED
                    SELLING_METHOD_UNKNOWN -> {
                        throw BadRequestException("New selling method cannot be ${newSettings.sellingMethod}")
                    }
                }
                if (dbBrandLink.shopifySellingMethod != newSellingMethod || dbBrandLink.shopifySellingMethodUpdatedAt == null) {
                    dbBrandLink.updateShopifySellingMethod(newSellingMethod, clock.currentInstant())
                    shouldTriggerInventoryResync = shouldTriggerInventoryResync || dbBrandLink.inventory_sync_enabled
                    shouldTriggerPriceResync = shouldTriggerPriceResync || dbBrandLink.pushPrices
                }
            }

            if (newSettings.inventorySyncMode != null) {
                val oldInventorySyncMode = dbBrandLink.inventorySyncMode
                when (newSettings.inventorySyncMode!!) {
                    ALL_LOCATIONS -> if (dbBrandLink.inventorySyncMode != ALL_LOCATIONS) {
                        dbBrandLink.inventorySyncMode = ALL_LOCATIONS
                        shouldTriggerInventoryResync = true
                    }

                    ACTIVE_LOCATIONS -> if (dbBrandLink.inventorySyncMode != ACTIVE_LOCATIONS) {
                        dbBrandLink.inventorySyncMode = ACTIVE_LOCATIONS
                        shouldTriggerInventoryResync = true
                    }

                    SELECTED_LOCATIONS -> {
                        dbBrandLink.inventorySyncMode = SELECTED_LOCATIONS
                        val locationsChanged = updateInventorySyncLocations(
                            session = session,
                            dbBrandLink = dbBrandLink,
                            oldInventorySyncMode = oldInventorySyncMode,
                            posLocationExternalIds = newSettings.inventorySyncLocations.mapToSet { it.id!! },
                        )
                        shouldTriggerInventoryResync = shouldTriggerInventoryResync || locationsChanged
                    }

                    PosLocationInventorySyncMode.POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN -> {
                        throw BadRequestException("New inventory sync mode cannot be ${newSettings.inventorySyncMode}")
                    }
                }
            }

            var contentSyncBackfillRequest: ContentSyncBackfillRequest? = null
            if (isContentSyncAvailableToBrand(session, dbBrandLink)) {
                contentSyncBackfillRequest = updateContentSyncSettings(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    legacyRequestedContentSync = newSettings.contentSync,
                    requestedFieldSettings = newSettings.contentSyncFieldSettings,
                )
            }

            if (newSettings.priceSyncPreferenceSelection != null) {
                val newBehavior = when (newSettings.priceSyncPreferenceSelection!!) {
                    PRICE_SYNC_DEFAULT_SYNCING,
                    PRICE_SYNC_PRESERVE_MARGIN_SYNCING,
                    -> DbBrandLink.OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING
                    PRICE_SYNC_SOT_ONLY_SYNCING -> DbBrandLink.OngoingPriceSyncBehavior.SOT_ONLY_SYNCING
                    PRICE_SYNC_PREFERENCE_SELECTION_UNKNOWN -> throw BadRequestException(
                        "priceSyncPreferenceSelection cannot be ${newSettings.priceSyncPreferenceSelection}",
                    )
                }
                dbBrandLink.updateOngoingPriceSyncBehavior(newBehavior)
            }

            if (dbBrandLink.integrationOnboardingStage == NOT_STARTED) {
                dbBrandLink.transitionIntegrationOnboardingStage(PREFERENCES_SAVED)
            }

            session.update(dbBrandLink)

            if (shouldTriggerInventoryResync) {
                jobPublisher.publish(FaireBrandInventoryPusherJob(dbBrandLink.faire_brand.token, syncAll = true))
            }

            // Price sync should only happen after onboarding stage has been set to PREFERENCES_SAVED
            if (shouldTriggerPriceResync) {
                val marginToPreserveOnFaire = getMarginToPreserveOnFaire(
                    pushAllPrices = pushAllPrices,
                    oldPriceConversionSettingData = oldPriceConversionSettingData,
                    priceSyncPreferenceSelection = newSettings.priceSyncPreferenceSelection,
                )
                jobPublisher.publish(
                    FaireBrandPushAllPricesJob(
                        identifierToken = dbBrandLink.token,
                        marginToPreserveOnFaire = marginToPreserveOnFaire,
                        pushPricesOnlyIfPriceSyncIsOn = false,
                    ),
                )
            }

            if (shouldTriggerOutOfStockPolicyPush &&
                settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)
            ) {
                jobPublisher.publish(FaireProductPushAllOutOfStockPoliciesJob(brandLinkToken = dbBrandLink.token))
            }

            if (shouldTriggerPreorderClassificationRefresh) {
                jobPublisher.publish(RefreshBrandPreorderStatusesJob(brandLinkToken = dbBrandLink.token))
            }

            if (shouldTriggerSellingPlanGroupPull) {
                jobPublisher.publish(ShopifyPullAllSellingPlanGroupsJob(posLinkToken = dbBrandLink.pos_link.token))
            }

            contentSyncBackfillRequest?.let { request ->
                when (request) {
                    is ContentSyncBackfillRequest.AllEnabledFields -> jobPublisher.publish(
                        FaireProductPushAllContentJob(brandLinkToken = dbBrandLink.token),
                    )
                    is ContentSyncBackfillRequest.NewlyEnabledFields -> jobPublisher.publish(
                        FaireProductPushScopedContentJob(
                            brandLinkToken = dbBrandLink.token,
                            fields = request.fields,
                        ),
                    )
                }
            }

            brandLinkSettingsResponseBuilder.build(session, dbBrandLink)
        }
        val transition = preorderSyncTransition
        if (transition != null) {
            val action = if (transition.enabled) "enabled" else "disabled"
            logger.info(
                "Brand $action Shopify preorder sync",
                CustomLogDetails.metadata(
                    mapOf(
                        "brandName" to transition.brandName,
                        "preorderSyncEnabled" to transition.enabled,
                        "preorderSignalSources" to transition.signalSources,
                    ),
                ) + mapOf(LogMetadataKeys.BRAND_TOKEN to transition.brandToken.id),
            )
        }
        return updatedSettings
    }

    fun getBrandSourceOfTruthPrice(
        brandLinkId: Id<DbBrandLink>,
    ): SourceOfTruthPrice = transactor.callReplicaReadOnly { session ->
        val dbBrandLink = session.load(brandLinkId)

        if (
            dbBrandLink.linkState != BrandLinkState.LINKED ||
            dbBrandLink.pos_link.linkState != PosLink.PosLinkState.LINKED ||
            !dbBrandLink.pushPrices
        ) {
            return@callReplicaReadOnly INAPPLICABLE
        }

        when {
            dbBrandLink.price_conversion_settings.isRetailPriceSourceOfTruth() -> RETAIL
            dbBrandLink.price_conversion_settings.isWholesalePriceSourceOfTruth() -> WHOLESALE
            else -> {
                logger.error(
                    "DbBrandLink ${dbBrandLink.id} does not have a price percentage of 100 for either retail or wholesale",
                )
                INAPPLICABLE
            }
        }
    }

    private fun updateShopifySettings(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        newShopifySettings: BrandShopifySettings,
    ) {
        val dbShopifyOrderConversionSettings = dbBrandLink.shopify_order_conversion_settings
        if (newShopifySettings.order_commission != null) {
            dbShopifyOrderConversionSettings.shopify_order_commission_location = newShopifySettings.order_commission!!
        }

        if (newShopifySettings.order_payment != null) {
            dbShopifyOrderConversionSettings.shopify_order_payment_status = newShopifySettings.order_payment!!
        }

        if (newShopifySettings.order_name != null) {
            dbShopifyOrderConversionSettings.shopify_order_name = newShopifySettings.order_name!!
        }

        val newShareShopifyPerformanceDataWithFaire = newShopifySettings.shareShopifyPerformanceDataWithFaire

        if (newShareShopifyPerformanceDataWithFaire != null) {
            val existingDbBrandLinkShopifyPerformanceTrackingSetting =
                dbBrandLink.shopifyPerformanceTrackingSetting

            if (
                existingDbBrandLinkShopifyPerformanceTrackingSetting?.shareShopifyPerformanceDataWithFaire ==
                newShareShopifyPerformanceDataWithFaire
            ) {
                return
            }

            if (existingDbBrandLinkShopifyPerformanceTrackingSetting == null) {
                brandLinkShopifyPerformanceTrackingFactory.create(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    shareShopifyPerformanceTrackingWithFaire = newShareShopifyPerformanceDataWithFaire,
                )
            } else {
                existingDbBrandLinkShopifyPerformanceTrackingSetting.shareShopifyPerformanceDataWithFaire =
                    newShareShopifyPerformanceDataWithFaire
                session.update(existingDbBrandLinkShopifyPerformanceTrackingSetting)
            }

            jobPublisher.publish(
                CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
                    identifierToken = dbBrandLink.token,
                ),
            )
        }
    }

    private fun isContentSyncAvailableToBrand(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
    ): Boolean {
        return productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)
    }

    private fun updateOrderCancellationSyncPreference(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        if (orderCancellationSyncPreference != OrderCancellationSyncPreference.OFF
            && dbBrandLink.linkState != BrandLinkState.LINKED
        ) {
            throw BadRequestException("Cannot toggle order cancellation sync setting in ${dbBrandLink.linkState}")
        }

        dbBrandLink.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)
    }

    private fun validateFulfillmentSyncPreference(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentSyncPreference: FulfillmentSyncPreference,
    ) {
        if (settings.get(brandToken, ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)) {
            return
        }

        // Only validate if changing TO INTEGRATION_TO_FAIRE or BIDIRECTIONAL
        if (fulfillmentSyncPreference == FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE ||
            fulfillmentSyncPreference == FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
        ) {
            val dbZones = FaireBrandShippingZoneQueries.getAllBrandShippingZones(session, brandToken)
            val hasFixedRateShippingZones = dbZones.any { it.shippingRateCard.isGuaranteedShipping() }
            if (!hasFixedRateShippingZones) {
                val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                val shippingConfigUrl = urlFactory.brandPortalShippingConfigurationUrl(brandToken).toString()
                val type = FulfillmentSyncException.Type.FULFILLMENT_SYNC_REQUIRES_FIXED_RATE_SHIPPING_ZONES
                throw FulfillmentSyncException(
                    type = type,
                    localizedMessage = type.localizedMessageWithFormatArgs(shippingConfigUrl),
                )
            }
        }
    }

    private fun togglePushOrderSetting(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        pushOrders: Boolean,
    ) {
        if (pushOrders && dbBrandLink.linkState != BrandLinkState.LINKED) {
            throw BadRequestException("Cannot toggle order sync setting in ${dbBrandLink.linkState}")
        }

        if (pushOrders) {
            dbBrandLink.enablePushOrders(clock.currentInstant())
        } else {
            dbBrandLink.disablePushOrders()
        }
    }

    private fun resolveDefaultMinOrderQuantity(
        brandToken: Token<BRAND>,
        defaultCaseSize: Int,
        currentDefaultMinOrderQuantity: Int,
        newDefaultMinOrderQuantity: Int?,
    ): Int {
        if (!settings.get(brandToken, ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116)) {
            return minOf(defaultCaseSize, ImportQuantityLimits.MAX_UNITS)
        }
        if (newDefaultMinOrderQuantity == null || newDefaultMinOrderQuantity == currentDefaultMinOrderQuantity) {
            return currentDefaultMinOrderQuantity
        }
        if (newDefaultMinOrderQuantity % defaultCaseSize != 0) {
            throw BadRequestException(
                "Minimum order quantity must be a multiple of the case size ($defaultCaseSize).",
            )
        }
        return newDefaultMinOrderQuantity
    }

    private fun updateUntrackedInventoryHandling(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        newUntrackedInventoryHandling: RetailerPosBrandLinkSettings.UntrackedInventoryHandling,
    ): Boolean {
        val newHandling = UntrackedInventoryHandling.valueOf(newUntrackedInventoryHandling.name)
        val currentHandling = dbBrandLink.untrackedInventoryHandling
        if (currentHandling == newHandling) {
            return false
        }

        dbBrandLink.untrackedInventoryHandling = newHandling
        return dbBrandLink.inventory_sync_enabled && newHandling == MIRROR_POS
    }

    private fun toggleInventorySyncSetting(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        inventorySync: Boolean,
    ): Boolean {
        if (dbBrandLink.linkState != BrandLinkState.LINKED) {
            throw BadRequestException("Cannot toggle inventory sync setting in ${dbBrandLink.linkState}")
        }

        if (inventorySync) {
            dbBrandLink.enableInventorySync()
            return true // Inventory was enabled, trigger resync
        } else {
            dbBrandLink.disableInventorySync()
            return false
        }
    }

    private fun updateInventorySyncLocations(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        oldInventorySyncMode: PosLocationInventorySyncMode,
        posLocationExternalIds: Set<String>,
    ): Boolean {
        val dbPosLocations = PosLocationQueries.findActiveByExternalIds(
            session = session,
            posLinkId = dbBrandLink.pos_link.id,
            externalIds = posLocationExternalIds,
        )
        if (dbPosLocations.size < posLocationExternalIds.size) {
            val notFoundLocationExternalIds = posLocationExternalIds - dbPosLocations.mapToSet { it.external_id }
            throw BadRequestException("Cannot find location for IDs: $notFoundLocationExternalIds")
        }

        val dbLocationsToRemove = dbBrandLink.inventorySyncPosLocations
            .filterNot { it.external_id in posLocationExternalIds }
            .toSet()
        val existingLocationExternalIds = dbBrandLink.inventorySyncPosLocations.map { it.external_id }
        val dbPosLocationsToAdd = dbPosLocations.filterNot { it.external_id in existingLocationExternalIds }

        dbBrandLink.inventorySyncPosLocations.removeAll(dbLocationsToRemove)
        dbBrandLink.inventorySyncPosLocations.addAll(dbPosLocationsToAdd)

        // Return true if we should trigger a resync
        return oldInventorySyncMode != SELECTED_LOCATIONS ||
            dbLocationsToRemove.isNotEmpty() ||
            dbPosLocationsToAdd.isNotEmpty()
    }

    private fun toggleAutomaticProductMatchingSetting(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        automaticProductMatching: Boolean,
    ) {
        if (dbBrandLink.linkState != BrandLinkState.LINKED) {
            throw BadRequestException("Cannot toggle automatic product matching setting in ${dbBrandLink.linkState}")
        }

        if (automaticProductMatching) {
            dbBrandLink.enableAutomaticProductMatching()

            brandProductOptionMatcher.runAutomaticProductMatchingAsync(
                brandLinkToken = dbBrandLink.token,
            )
        } else {
            dbBrandLink.disableAutomaticProductMatching()
        }
    }

    private sealed interface ContentSyncBackfillRequest {
        data object AllEnabledFields : ContentSyncBackfillRequest

        data class NewlyEnabledFields(
            val fields: Set<ContentSyncField>,
        ) : ContentSyncBackfillRequest
    }

    private data class PreorderSyncTransition(
        val brandName: String,
        val brandToken: Token<BRAND>,
        val enabled: Boolean,
        val signalSources: String,
    )

    private fun updateContentSyncSettings(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        legacyRequestedContentSync: Boolean?,
        requestedFieldSettings: RetailerPosBrandLinkSettings.ContentSyncFieldSettings?,
    ): ContentSyncBackfillRequest? {
        requireRequest(requestedFieldSettings != null) {
            "Content sync field settings are required"
        }

        val beforeEffective = effectiveEnabledContentSyncFields(session, dbBrandLink)

        val masterChanging = legacyRequestedContentSync != null &&
            legacyRequestedContentSync != dbBrandLink.contentSyncEnabled
        val fieldsChanging = hasContentSyncFieldChanges(session, dbBrandLink, requestedFieldSettings)

        if (masterChanging || fieldsChanging) {
            requireContentSyncToggleable(session, dbBrandLink)
        }

        when (legacyRequestedContentSync) {
            true -> dbBrandLink.enableContentSyncMaster(clock.currentInstant())
            false -> dbBrandLink.disableContentSyncMaster()
            null -> Unit
        }

        applyContentSyncFieldSettings(session, dbBrandLink, requestedFieldSettings)

        val afterEffective = effectiveEnabledContentSyncFields(session, dbBrandLink)
        val newlyEnabled = afterEffective - beforeEffective

        return when {
            newlyEnabled.size == ContentSyncFieldConfig.ALL.size -> ContentSyncBackfillRequest.AllEnabledFields
            newlyEnabled.isNotEmpty() -> ContentSyncBackfillRequest.NewlyEnabledFields(newlyEnabled)
            else -> null
        }
    }

    private fun effectiveEnabledContentSyncFields(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
    ): Set<ContentSyncField> {
        if (!dbBrandLink.contentSyncMasterEnabled) {
            return setOf()
        }
        return ContentSyncFieldConfig.ALL
            .filter { it.current(dbBrandLink) }
            .mapToSet { it.contentSyncField }
    }

    private fun hasContentSyncFieldChanges(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        fieldSettings: RetailerPosBrandLinkSettings.ContentSyncFieldSettings,
    ): Boolean {
        return ContentSyncFieldConfig.ALL.any { field ->
            val requested = field.requested(fieldSettings)
            requested != null && requested != field.current(dbBrandLink)
        }
    }

    private fun applyContentSyncFieldSettings(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        fieldSettings: RetailerPosBrandLinkSettings.ContentSyncFieldSettings,
    ) {
        val changedFields = ContentSyncFieldConfig.ALL.filter { field ->
            val requested = field.requested(fieldSettings)
            requested != null && requested != field.current(dbBrandLink)
        }

        if (changedFields.isEmpty()) {
            return
        }

        val now = clock.currentInstant()
        for (field in changedFields) {
            if (field.requested(fieldSettings) == true) {
                field.enable(dbBrandLink, now)
            } else {
                field.disable(dbBrandLink)
            }
        }
    }

    private fun requireContentSyncToggleable(session: WriteSession, dbBrandLink: DbBrandLink) {
        requireRequest(dbBrandLink.linkState == BrandLinkState.LINKED) {
            "Cannot toggle content sync setting in ${dbBrandLink.linkState}"
        }
    }

    private fun togglePushPricesSetting(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        pushPrices: Boolean,
    ) {
        if (dbBrandLink.linkState != BrandLinkState.LINKED) {
            throw BadRequestException("Cannot toggle push prices setting in ${dbBrandLink.linkState}")
        }

        if (pushPrices) {
            dbBrandLink.enablePushPrices(clock.currentInstant())
        } else {
            dbBrandLink.disablePushPrices()
        }
    }

    private fun getMarginToPreserveOnFaire(
        pushAllPrices: Boolean,
        oldPriceConversionSettingData: PriceConversionSetting,
        priceSyncPreferenceSelection: PriceSyncPreferenceSelection?,
    ): PriceConversionSetting? {
        val shouldPreserveMargin = priceSyncPreferenceSelection != PRICE_SYNC_DEFAULT_SYNCING
        return if (shouldPreserveMargin && pushAllPrices) oldPriceConversionSettingData else null
    }

    // TODO(FD-254211): remove this alias once we rename the field in the proto
    private val RetailerPosBrandLinkSettings.automaticProductMatching
        get() = automatic_sku_matching
}
