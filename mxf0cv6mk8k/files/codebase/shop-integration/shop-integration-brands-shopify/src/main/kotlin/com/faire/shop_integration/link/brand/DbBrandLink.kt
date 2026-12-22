package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.fromJson
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.BrandLinkSetupStage.COMPLETED
import com.faire.shop_integration.BrandLinkSetupStage.FAILED
import com.faire.shop_integration.BrandLinkSetupStage.MATCHING
import com.faire.shop_integration.BrandLinkSetupStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSetupStage.PULLING_FROM_FAIRE
import com.faire.shop_integration.BrandLinkSetupStage.PULLING_FROM_POS
import com.faire.shop_integration.BrandLinkSetupStage.READY_TO_START
import com.faire.shop_integration.BrandLinkSetupStage.STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.INTEGRATION_ONBOARDING_STAGE_UNKNOWN
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.OrderCancellationSyncPreference.OFF
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PosLocationInventorySyncMode.ACTIVE_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.exception.UnlinkedStateException
import com.faire.shop_integration.faire.brand.DbFaireBrand
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.DbShopifyOrderConversionSettings
import com.faire.shop_integration.onboarding.BrandIntegrationOnboardingStageStateMachine
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.yawn.YawnEntity
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod as ProtoSellingMethod
import com.faire.shop_integration.RetailerPosBrandLinkSettings.UntrackedInventoryHandling as ProtoUntrackedInventoryHandling

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "brand_links")
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandLink : DbEntity, DbExposedEntity<RETAILER_POS_BRAND_LINK>, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLink>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_POS_BRAND_LINK>
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var linkState: BrandLinkState
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var pos_link: DbPosLink
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var faire_brand: DbFaireBrand

    @Column
    @Enumerated(value = EnumType.STRING)
    var setupStage: BrandLinkSetupStage = NOT_STARTED
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var integrationOnboardingStage: IntegrationOnboardingStage = INTEGRATION_ONBOARDING_STAGE_UNKNOWN
        internal set

    // TODO(FD-254211): This column used to be used for matching products by SKU, but we have changed our matching logic.
    // Should rename this column to be more general to product matching.
    @Column(nullable = false, name = "automatic_sku_matching")
    var automaticProductMatching: Boolean = false
        protected set

    @Column(nullable = false)
    var push_orders: Boolean = false
        protected set

    @Column(nullable = true)
    var push_orders_enabled_at: Instant? = null
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var orderCancellationSyncPreference: OrderCancellationSyncPreference = OFF
        protected set

    @Column(nullable = false)
    var pushPrices: Boolean = false
        protected set

    @Column(nullable = true)
    var pushPricesEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var inventory_sync_enabled: Boolean = false
        protected set

    @Column
    var deduct_tester_inventory: Boolean = false

    @Column
    protected var order_tags: String = """["Faire","Wholesale"]"""

    @Embedded
    var shopify_order_conversion_settings: DbShopifyOrderConversionSettings = DbShopifyOrderConversionSettings()

    @Embedded
    var price_conversion_settings: DbPriceConversionSetting = DbPriceConversionSetting()
        protected set

    @Column
    var defaultCaseSize: Int = 1

    @Column
    var defaultMinOrderQuantity: Int = 1

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var shopifySellingMethod: ShopifySellingMethod = ShopifySellingMethod.UNIT
        protected set

    @Column(nullable = true)
    var shopifySellingMethodUpdatedAt: Instant? = null

    @Column(name = "last_sku_matching_job_started_at")
    var lastProductMatchingJobStartedAt: Instant? = null

    @Column(name = "last_sku_matching_job_completed_at")
    var lastProductMatchingJobCompletedAt: Instant? = null

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbPosLocation::class)
    @JoinTable(
        name = "brand_inventory_sync_pos_locations",
        joinColumns = [JoinColumn(name = "brand_link_id")],
        inverseJoinColumns = [JoinColumn(name = "pos_location_id")],
    )
    var inventorySyncPosLocations: MutableSet<DbPosLocation> = mutableSetOf()

    // We have to use @OneToMany to avoid the N+1 problem
    @OneToMany(fetch = FetchType.LAZY, mappedBy = "brandLink")
    private var shopifyPerformanceTrackingSettings =
        mutableListOf<DbBrandLinkShopifyPerformanceTrackingSetting>()

    val shopifyPerformanceTrackingSetting: DbBrandLinkShopifyPerformanceTrackingSetting?
        get() = shopifyPerformanceTrackingSettings.firstOrNull()

    @Column
    @Enumerated(value = EnumType.STRING)
    var inventorySyncMode: PosLocationInventorySyncMode = ALL_LOCATIONS

    @Column(nullable = true)
    @Enumerated(value = EnumType.STRING)
    var untrackedInventoryHandling: UntrackedInventoryHandling? = null

    @Column(nullable = false)
    var pushNames: Boolean = false
        protected set

    @Column(nullable = true)
    var pushNamesEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushDescriptions: Boolean = false
        protected set

    @Column(nullable = true)
    var pushDescriptionsEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushImages: Boolean = false
        protected set

    @Column(nullable = true)
    var pushImagesEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushSku: Boolean = false
        protected set

    @Column(nullable = true)
    var pushSkuEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushUpc: Boolean = false
        protected set

    @Column(nullable = true)
    var pushUpcEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushHarmonizedSystemCode: Boolean = false
        protected set

    @Column(nullable = true)
    var pushHarmonizedSystemCodeEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushWeight: Boolean = false
        protected set

    @Column(nullable = true)
    var pushWeightEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    var pushCountryOfOrigin: Boolean = false
        protected set

    @Column(nullable = true)
    var pushCountryOfOriginEnabledAt: Instant? = null
        protected set

    @Column(name = "sync_out_of_stock_policy", nullable = false)
    var outOfStockPolicySync: Boolean = false
        protected set

    @Column(name = "sync_out_of_stock_policy_enabled_at", nullable = true)
    var outOfStockPolicySyncEnabledAt: Instant? = null
        protected set

    // Master content-sync toggle, persisted independently of the per-field push_* flags and written by
    // every enable/disable path (see BrandLinkSettingsCRUDService). All sync gating reads this bit (via
    // toContentSyncSettings/isImageContentSyncEnabled/isTextContentSyncEnabled), so turning it off
    // disables content sync regardless of the push_* flags.
    //
    // For brands on per-field controls, turning master off deliberately leaves the push_* flags intact so
    // re-enabling restores their previous selection instead of defaulting every field back on. Legacy
    // callers have no field-level UI, so for them master and the push_* flags stay in lockstep -- a legacy
    // master-off clears the selection, exactly as it behaved before this column existed.
    @Column(nullable = false)
    var contentSyncMasterEnabled: Boolean = false
        protected set

    @Column(nullable = true)
    var contentSyncMasterEnabledAt: Instant? = null
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var fulfillmentSyncPreference: FulfillmentSyncPreference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var ongoingPriceSyncBehavior: OngoingPriceSyncBehavior = OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING
        protected set

    // this is actually @OneToOne but this avoids an N+1 by using LAZY
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "brand_link_id",
        referencedColumnName = "id",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    private val _releaseStatuses: MutableList<DbBrandLinkReleaseStatuses> = mutableListOf()

    @Column
    @Enumerated(value = EnumType.STRING)
    var importProductsToFaireAs: BrandCatalogImport.ProductCreationLifecycleState? = null

    var releaseStatuses: DbBrandLinkReleaseStatuses?
        get() = _releaseStatuses.firstOrNull()
        set(value) {
            _releaseStatuses.clear()
            if (value != null) {
                _releaseStatuses.add(value)
            }
        }

    fun moveToLinkingState() {
        require(linkState != BrandLinkState.LINKED)
        require(pos_link.linkState == PosLinkState.LINKING)
        linkState = BrandLinkState.LINKING
        setupStage = NOT_STARTED
    }

    fun moveToLinkedState() {
        require(linkState != BrandLinkState.UNLINKED)
        require(pos_link.linkState == PosLinkState.LINKED)
        linkState = BrandLinkState.LINKED
    }

    fun moveToUnlinkedState() {
        linkState = BrandLinkState.UNLINKED
    }

    fun enableAutomaticProductMatching() {
        automaticProductMatching = true
    }

    fun disableAutomaticProductMatching() {
        automaticProductMatching = false
        lastProductMatchingJobStartedAt = null
        lastProductMatchingJobCompletedAt = null
    }

    fun enablePushOrders(now: Instant) {
        push_orders = true
        push_orders_enabled_at = now
    }

    fun disablePushOrders() {
        push_orders = false
        push_orders_enabled_at = null
    }

    fun updateOrderCancellationSyncPreference(orderCancellationSyncPreference: OrderCancellationSyncPreference) {
        this.orderCancellationSyncPreference = orderCancellationSyncPreference
    }

    fun updateFulfillmentSyncPreference(fulfillmentSyncPreference: FulfillmentSyncPreference) {
        this.fulfillmentSyncPreference = fulfillmentSyncPreference
    }

    fun updateOngoingPriceSyncBehavior(ongoingPriceSyncBehavior: OngoingPriceSyncBehavior) {
        this.ongoingPriceSyncBehavior = ongoingPriceSyncBehavior
    }

    fun updateShopifySellingMethod(shopifySellingMethod: ShopifySellingMethod, now: Instant) {
        this.shopifySellingMethod = shopifySellingMethod
        this.shopifySellingMethodUpdatedAt = now
    }

    fun enablePushPrices(now: Instant) {
        pushPrices = true
        pushPricesEnabledAt = now
    }

    fun disablePushPrices() {
        pushPrices = false
        pushPricesEnabledAt = null
    }

    fun enableContentSync(now: Instant) {
        pushNames = true
        pushDescriptions = true
        pushImages = true
        pushNamesEnabledAt = now
        pushDescriptionsEnabledAt = now
        pushImagesEnabledAt = now

        pushSku = true
        pushUpc = true
        pushHarmonizedSystemCode = true
        pushWeight = true
        pushCountryOfOrigin = true
        pushSkuEnabledAt = now
        pushUpcEnabledAt = now
        pushHarmonizedSystemCodeEnabledAt = now
        pushWeightEnabledAt = now
        pushCountryOfOriginEnabledAt = now

        enableContentSyncMaster(now)
    }

    fun enablePushNames(now: Instant) {
        pushNames = true
        pushNamesEnabledAt = now
    }

    fun enablePushDescriptions(now: Instant) {
        pushDescriptions = true
        pushDescriptionsEnabledAt = now
    }

    fun enablePushImages(now: Instant) {
        pushImages = true
        pushImagesEnabledAt = now
    }

    fun enablePushSku(now: Instant) {
        pushSku = true
        pushSkuEnabledAt = now
    }

    fun enablePushUpc(now: Instant) {
        pushUpc = true
        pushUpcEnabledAt = now
    }

    fun enablePushHarmonizedSystemCode(now: Instant) {
        pushHarmonizedSystemCode = true
        pushHarmonizedSystemCodeEnabledAt = now
    }

    fun enablePushWeight(now: Instant) {
        pushWeight = true
        pushWeightEnabledAt = now
    }

    fun enablePushCountryOfOrigin(now: Instant) {
        pushCountryOfOrigin = true
        pushCountryOfOriginEnabledAt = now
    }

    fun disablePushNames() {
        pushNames = false
        pushNamesEnabledAt = null
    }

    fun disablePushDescriptions() {
        pushDescriptions = false
        pushDescriptionsEnabledAt = null
    }

    fun disablePushImages() {
        pushImages = false
        pushImagesEnabledAt = null
    }

    fun disablePushSku() {
        pushSku = false
        pushSkuEnabledAt = null
    }

    fun disablePushUpc() {
        pushUpc = false
        pushUpcEnabledAt = null
    }

    fun disablePushHarmonizedSystemCode() {
        pushHarmonizedSystemCode = false
        pushHarmonizedSystemCodeEnabledAt = null
    }

    fun disablePushWeight() {
        pushWeight = false
        pushWeightEnabledAt = null
    }

    fun disablePushCountryOfOrigin() {
        pushCountryOfOrigin = false
        pushCountryOfOriginEnabledAt = null
    }

    fun enableOutOfStockPolicySync(now: Instant) {
        outOfStockPolicySync = true
        outOfStockPolicySyncEnabledAt = now
    }

    fun disableOutOfStockPolicySync() {
        outOfStockPolicySync = false
        outOfStockPolicySyncEnabledAt = null
    }

    @VisibleForTesting
    fun enableShopifyFulfillmentSync() {
        fulfillmentSyncPreference = FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
    }

    @VisibleForTesting
    fun disableShopifyFulfillmentSync() {
        fulfillmentSyncPreference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
    }

    @VisibleForTesting
    fun enableBidirectionalFulfillmentSync() {
        fulfillmentSyncPreference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
    }

    fun disableContentSync() {
        pushNames = false
        pushDescriptions = false
        pushImages = false
        pushSku = false
        pushUpc = false
        pushHarmonizedSystemCode = false
        pushWeight = false
        pushCountryOfOrigin = false
        pushNamesEnabledAt = null
        pushDescriptionsEnabledAt = null
        pushImagesEnabledAt = null
        pushSkuEnabledAt = null
        pushUpcEnabledAt = null
        pushHarmonizedSystemCodeEnabledAt = null
        pushWeightEnabledAt = null
        pushCountryOfOriginEnabledAt = null

        // Also clears master so the unlink path (BrandLinkManager.turnOffBrandAutomationSettings),
        // which only calls this bulk method, fully disables content sync.
        disableContentSyncMaster()
    }

    val contentSyncEnabled: Boolean
        get() = contentSyncMasterEnabled

    val anyContentSyncFieldEnabled: Boolean
        get() = pushNames ||
            pushDescriptions ||
            pushImages ||
            pushSku ||
            pushUpc ||
            pushHarmonizedSystemCode ||
            pushWeight ||
            pushCountryOfOrigin

    fun enableContentSyncMaster(now: Instant) {
        if (!contentSyncMasterEnabled) {
            contentSyncMasterEnabledAt = now
        }
        contentSyncMasterEnabled = true
    }

    fun disableContentSyncMaster() {
        contentSyncMasterEnabled = false
        contentSyncMasterEnabledAt = null
    }

    @get:VisibleForTesting
    val fullContentSyncEnabled: Boolean
        get() = pushNames &&
            pushDescriptions &&
            pushImages &&
            pushSku &&
            pushUpc &&
            pushHarmonizedSystemCode &&
            pushWeight &&
            pushCountryOfOrigin

    fun enableInventorySync() {
        inventory_sync_enabled = true
    }

    fun disableInventorySync() {
        inventory_sync_enabled = false
    }

    fun resetInventorySync() {
        inventorySyncMode = ALL_LOCATIONS
        disableInventorySync()
    }

    fun getRetailerPosBrandLinkSettings(
        session: ReadSession,
        gson: Gson,
    ): RetailerPosBrandLinkSettings {
        val inventorySyncLocations = if (inventory_sync_enabled) {
            when (inventorySyncMode) {
                ALL_LOCATIONS, ACTIVE_LOCATIONS -> PosLocationQueries.findActiveLocations(session, pos_link.id)
                SELECTED_LOCATIONS -> inventorySyncPosLocations.filter { it.status == DbPosLocation.Status.ACTIVE }
                POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN -> listOf()
            }
        } else {
            listOf()
        }

        val shareShopifyPerformanceDataWithFaire = shopifyPerformanceTrackingSetting
            ?.shareShopifyPerformanceDataWithFaire ?: false

        val shopifySettings = BrandShopifySettings(
            order_payment = shopify_order_conversion_settings.shopify_order_payment_status,
            order_commission = shopify_order_conversion_settings.shopify_order_commission_location,
            order_name = shopify_order_conversion_settings.shopify_order_name,
            shareShopifyPerformanceDataWithFaire = shareShopifyPerformanceDataWithFaire,
        )

        return RetailerPosBrandLinkSettings(
            push_orders = push_orders,
            orderCancellationSyncPreference = orderCancellationSyncPreference,
            inventory_sync = inventory_sync_enabled,
            automatic_sku_matching = automaticProductMatching,
            pushPrices = pushPrices,
            order_tags = getOrderTags(gson),
            deduct_tester_inventory = deduct_tester_inventory,
            shopify_settings = shopifySettings,
            retail_price_conversion_setting = PriceConversionSetting(
                percentage = price_conversion_settings.retail_price_percentage,
            ),
            wholesale_price_conversion_setting = PriceConversionSetting(
                percentage = price_conversion_settings.wholesale_price_percentage,
            ),
            defaultCaseSize = defaultCaseSize,
            defaultMinOrderQuantity = defaultMinOrderQuantity,
            inventorySyncLocations = inventorySyncLocations.map { it.toWire() },
            inventorySyncMode = inventorySyncMode,
            importProductsToFaireAs = importProductsToFaireAs,
            contentSync = contentSyncEnabled,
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
            sellingMethod = ProtoSellingMethod.valueOf(shopifySellingMethod.name),
            fulfillmentSyncPreference = fulfillmentSyncPreference,
            untrackedInventoryHandling = untrackedInventoryHandling?.let {
                ProtoUntrackedInventoryHandling.valueOf(it.name)
            },
            outOfStockPolicySync = outOfStockPolicySync,
        )
    }

    fun setOrderTags(gson: Gson, newTags: List<String>) {
        order_tags = gson.toJson(newTags)
    }

    fun getOrderTags(gson: Gson): List<String> = gson.fromJson(order_tags)

    // Returns boolean that represents whether our current stage is equivalent to newStage
    fun advanceSetupStage(newStage: BrandLinkSetupStage): Boolean {
        val currentSetupStageIndex = ORDERED_SETUP_STAGES.indexOf(setupStage)
        val newSetupStageIndex = ORDERED_SETUP_STAGES.indexOf(newStage)

        if (linkState == BrandLinkState.UNLINKED) {
            throw UnlinkedStateException("Cannot advance brand in link state $linkState")
        }

        return when {
            newSetupStageIndex == currentSetupStageIndex + 1 -> {
                setupStage = newStage
                true
            }
            currentSetupStageIndex == newSetupStageIndex -> true
            currentSetupStageIndex > newSetupStageIndex -> false
            else -> throw IllegalStateException("Cannot move setup stage from $setupStage to $newStage")
        }
    }

    fun transitionIntegrationOnboardingStage(stageToTransitionTo: IntegrationOnboardingStage) {
        BrandIntegrationOnboardingStageStateMachine.transitionOrError(this, stageToTransitionTo)
    }

    fun markSetupStageFailed() {
        setupStage = FAILED
    }

    /**
     * [markSetupStageFailed], but a no-op once the link has finished setting up. Returns whether it
     * applied. For callers that may be racing the run that owns the setup — see
     * [BrandLinkSetupFailureGuard].
     */
    fun tryMarkSetupStageFailed(): Boolean {
        if (!BrandLinkSetupFailureGuard.canMarkSetupFailed(linkState, setupStage)) {
            return false
        }
        setupStage = FAILED
        return true
    }

    fun resetSetupStage() {
        setupStage = READY_TO_START
    }

    fun resetIntegrationOnboardingStage() {
        integrationOnboardingStage = IntegrationOnboardingStage.NOT_STARTED
    }

    fun isActive(): Boolean {
        return ACTIVE_STATES.contains(linkState)
    }

    fun isForceUnlinked(): Boolean {
        return linkState == BrandLinkState.UNLINKED && pos_link.isForceUnlinked()
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            dbPosLink: DbPosLink,
            dbFaireBrand: DbFaireBrand,
            importProductsToFaireAsPublished: Boolean,
            automaticSkuMatching: Boolean = false,
            pushOrders: Boolean = false,
            pushPrices: Boolean = false,
            orderCancellationSyncPreference: OrderCancellationSyncPreference = OFF,
            fulfillmentSyncPreference: FulfillmentSyncPreference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
            outOfStockPolicySync: Boolean = false,
        ): DbBrandLink {
            val dbBrandLink = DbBrandLink().apply {
                val now = clock.currentInstant().toDateTime()
                token = Token.generate()
                pos_link = dbPosLink
                linkState = BrandLinkState.LINKING
                integrationOnboardingStage = IntegrationOnboardingStage.NOT_STARTED
                faire_brand = dbFaireBrand
                automaticProductMatching = automaticSkuMatching
                push_orders = pushOrders
                push_orders_enabled_at = if (pushOrders) clock.currentInstant() else null
                this.orderCancellationSyncPreference = orderCancellationSyncPreference
                this.fulfillmentSyncPreference = fulfillmentSyncPreference
                this.pushPrices = pushPrices
                pushPricesEnabledAt = if (pushPrices) clock.currentInstant() else null
                if (outOfStockPolicySync) {
                    enableOutOfStockPolicySync(clock.currentInstant())
                }
                createdAt = now
                updatedAt = now
                importProductsToFaireAs = if (importProductsToFaireAsPublished) {
                    BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
                } else {
                    null
                }
            }
            session.save(dbBrandLink)

            return dbBrandLink
        }
    }

    companion object {
        val ABILITIES = setOf(
            LinkCapability.PRODUCT_PULL,
            LinkCapability.INVENTORY_PULL,
            LinkCapability.ORDER_PULL,
            LinkCapability.ORDER_PUSH,
        )

        val SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES = setOf(
            LinkCapability.PRODUCT_PULL,
            LinkCapability.PRODUCT_PUSH,
            LinkCapability.INVENTORY_PULL,
            LinkCapability.ORDER_PULL,
            LinkCapability.ORDER_PUSH,
            LinkCapability.DRAFT_ORDER_PULL,
            LinkCapability.FULFILLMENT_ORDER_PULL,
            LinkCapability.FULFILLMENT_ORDER_PUSH,
            LinkCapability.CUSTOMER_PULL,
            LinkCapability.PUBLICATION_PULL,
            LinkCapability.PUBLICATION_PUSH,
            LinkCapability.METAOBJECT_PULL,
            LinkCapability.METAOBJECT_DEFINITION_PULL,
        )

        val ORDERED_SETUP_STAGES = listOf(
            READY_TO_START,
            NOT_STARTED,
            STARTED,
            PULLING_FROM_POS,
            PULLING_FROM_FAIRE,
            MATCHING,
            COMPLETED,
        )

        val ACTIVE_STATES = listOf(
            BrandLinkState.LINKING,
            BrandLinkState.LINKED,
        )
    }

    enum class BrandLinkState {
        /**
         * The Faire brand account is disconnected.
         */
        UNLINKED,

        /**
         * The Faire brand account is connected but in the initial setup state. ShopifySalesChannelBrandSetupJob is running.
         */
        LINKING,

        /**
         * The Faire brand account is connected and initial setup job is finished.
         */
        LINKED,
    }

    enum class ShopifySellingMethod {
        /** Brand manages products by the unit on Shopify. No normalization needed. */
        UNIT,
        /** Brand manages products by the case on Shopify. Normalize prices/inventory by case size. */
        CASE,
        /** Brand manages a mix of unit and case products. */
        MIXED,
    }

    enum class OngoingPriceSyncBehavior {
        /** Recompute derived field using preserve-margin logic (current behavior). */
        PRESERVE_MARGIN_SYNCING,

        /** Only update the SOT field; echo existing Faire value for the derived field. */
        SOT_ONLY_SYNCING,
    }
}
