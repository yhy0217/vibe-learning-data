package com.faire.test.shop_integration

import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionDeleterConfig
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerConfig
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionPullerConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerConfig
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerConfig
import com.faire.shop_integration.syncpos.shopify.metafield.ShopifyProductMetafieldPullerConfig
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.shop.ShopifyShopDetailsPullerConfig
import com.faire.syncjobs.configs.DbSyncConfig
import com.faire.syncjobs.configs.DbSyncConfigTable
import com.faire.syncjobs.configs.SyncConfig
import com.faire.syncjobs.configs.SyncConfigQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

@Singleton
@TagProductArea(ProductArea.FAIRESYNC)
class PopulateBrandsShopifyDbSyncConfigs @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : ResettableFake {
    private var setupComplete = false

    private val enabledSyncJobs = setOf(
        FaireBrandInventoryPusherConfig,
        FaireBrandOrderCancellerConfig,
        FaireBrandOrderPullerConfig,
        FaireBrandFulfillmentPusherConfig,
        FaireBrandProductPullerConfig,
        ShopifyBrandOrderPusherConfig,
        ShopifyInventoryByLocationDeleterConfig,
        ShopifyInventoryLevelPullerConfig,
        ShopifyLocationPullerConfig,
        ShopifyOrderPullerConfig,
        ShopifyProductDeleterConfig,
        ShopifyProductPullerConfig,
        ShopifyProductMetafieldPullerConfig,
        ShopifyShopDetailsPullerConfig,
        ShopifyCollectionForPerformanceTrackingPullerConfig,
        ShopifyCollectionPullerConfig,
        ShopifyCollectionDeleterConfig,
    )

    fun setup() {
        if (setupComplete) return
        createDbSyncConfigs(enabledSyncJobs)
        setupComplete = true
    }

    override fun reset() {
        setupComplete = false
    }

    fun overrideJobRunInterval(config: SyncConfig, duration: Duration) {
        transactor.callPrimary { session ->
            val dbSyncConfig = SyncConfigQueries.fetch(session, config)
            dbSyncConfig.jobRunIntervalSeconds = duration.standardSeconds
            session.save(dbSyncConfig)
        }
    }

    fun createDbSyncConfigs(syncConfigs: Collection<SyncConfig>) {
        transactor.callPrimary { session ->
            for (config in syncConfigs) {
                // Unlike in prod/staging, most tests want to sync all entities at once. Setting the job interval = task delay
                // ensures the task will sync 100% of available tokens.
                // If your test requires a different behavior, override the config.
                createDbSyncConfig(session, config)
            }
        }
    }

    private fun createDbSyncConfig(session: WriteSession, syncConfig: SyncConfig) {
        val alreadyExists = session.createYawnCriteria(DbSyncConfigTable) { dbSyncConfig ->
            addEq(dbSyncConfig.uniqueIdentifierName, syncConfig.uniqueIdentifierName)
        }.uniqueResult() != null
        if (alreadyExists) return
        val dbConfig = DbSyncConfig(syncConfig, jobRunIntervalSeconds = 20L, now = clock.currentDateTime())
        dbConfig.isEnabled = true
        session.save(dbConfig)
    }
}
