package com.faire.test.shop_integration

import com.expediagroup.graphql.client.ktor.GraphQLKtorClient
import com.faire.catalogs.products.inventory.InventoryServiceEventNoopModule
import com.faire.changetracking.ShopIntegrationChangeTrackingModule
import com.faire.common.RetailerToken
import com.faire.common.test.ResettableFake
import com.faire.core.env.ContainerType
import com.faire.core.event.PublishableEntityBackfillModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.http.FaireApiConfig
import com.faire.core.http.OkHttpClientModule
import com.faire.core.inject.newMultibinder
import com.faire.core.lifecycle.RunningServiceModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationModule
import com.faire.images.ImageHasherModule
import com.faire.money.MoneyModule
import com.faire.persistence.JobPublisherEntityListenerModule
import com.faire.persistence.schema_validators.AllTablesHavePrimaryKeySuppression
import com.faire.persistence.schema_validators.IndexNamesListIncludedColumnsSuppression
import com.faire.persistence.schema_validators.IndexesOnTokensAreUniqueSuppression
import com.faire.persistence.schema_validators.NoLargeDataTypesSuppression
import com.faire.persistence.schema_validators.NoRedundantIndexSuppression
import com.faire.persistence.schema_validators.UniqueIndexesAreProperlyNamedSuppression
import com.faire.products.inventory.CoreProductInventoryIdempotenceModule
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.faire.shop_integration.BrandsShopifyCoreModule
import com.faire.shop_integration.BrandsShopifyEntitiesModule
import com.faire.shop_integration.ShopIntegrationBrandsServiceClientModule
import com.faire.shop_integration.ShopIntegrationCatalogsServiceClientModule
import com.faire.shop_integration.ShopIntegrationInventoryServiceClientModule
import com.faire.shop_integration.ShopIntegrationShopifyCommonModule
import com.faire.shop_integration.ShopIntegrationWireCacheModule
import com.faire.shop_integration.authentication.shopify.FakeShopifyJwtAuthenticator
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.entity_listener.PosEntityListenerModule
import com.faire.shop_integration.exception.ShopIntegrationExceptionsModule
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.BrandWidgetClient
import com.faire.shop_integration.faire.brand.TestProductOptionEventConsumingModule
import com.faire.shop_integration.faire.brand.admin.ForShopifyImpersonationSurvey
import com.faire.shop_integration.faire.order.FaireOrderEventListener
import com.faire.shop_integration.home_resource.IntegrationFrontendReleaseEventConsumer
import com.faire.shop_integration.kinesis.PosEncodedJsonRecorderModule
import com.faire.shop_integration.logging.DebugLoggedTokenRefreshService
import com.faire.shop_integration.logging.DebugLoggingModule
import com.faire.shop_integration.pos.shopify.ShopifyServiceApi
import com.faire.shop_integration.pos.shopify.TestShopifySignatureValidationModule
import com.faire.shop_integration.sqldelight.SqlDelightModule
import com.faire.shop_integration.sync.FaireSyncSteadySyncModule
import com.faire.shop_integration.syncpos.FaireSyncIntegrationModule
import com.faire.shop_integration.syncpos.PosLinkLifecycleModule
import com.faire.shop_integration.syncpos.common.persistence.PosLinkPersistenceModule
import com.faire.shop_integration.syncpos.listener.PosLinkNotifier
import com.faire.shop_integration.syncpos.listener.PosLinkRecoveredAccessNotifier
import com.faire.shop_integration.syncpos.listener.PosShopDetailsListenerModule
import com.faire.shop_integration.syncpos.listener.PosSyncEventModule
import com.faire.shop_integration.syncpos.shopify.ShopifyCommonSyncIntegrationModule
import com.faire.shop_integration.syncpos.shopify.ShopifyPosProductPersistenceModule
import com.faire.shop_integration.syncpos.shopify.client.FakeShopifyServiceApi
import com.faire.shop_integration.syncpos.shopify.client.MockShopifyGraphQLApi
import com.faire.shop_integration.syncpos.shopify.client.ShopifyApiErrorListener
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLApi
import com.faire.shop_integration.syncpos.shopify.client.ShopifyPosLinkAuthenticationFailureListener
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullListenerModule
import com.faire.shop_integration.syncpos.shopify.reorder.NoOpCoreInsiderBenefitService
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.FakeBrandWidgetClient
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyInventoryService
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.image_download.TestImageDownloadModule
import com.faire.vendor.dx.DxManager
import com.faire.vendor.dx.TestDxApiModule
import com.faire.vendor.dx.TestDxCloudApiModule
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import com.google.inject.assistedinject.FactoryModuleBuilder
import com.google.inject.util.Modules
import io.github.resilience4j.retry.internal.RetryImpl
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.scope.ActionScopedProviderModule
import wisp.deployment.TESTING
import java.util.Optional
import java.util.concurrent.TimeUnit

private const val SHOP_INTEGRATION_APP_NAME = "shop-integration"
private const val TEST_CONFIG_NAME = "shop-integration-brands-shopify"
private const val GET_SUMMARY_LONG_POLLING_TIMEOUT_MILLIS = 10_000L

@TagProductArea(ProductArea.FAIRESYNC)
class TestBrandsShopifyModule(
    private val extraSettings: Set<ObjectSettingsCollectionDefinition> = setOf(),
    private val useRealShopifyJwtAuthenticator: Boolean = false,
    private val entitiesModule: Module = TestBrandsShopifyEntitiesModule,
    private val inventorySyncCompletionRecorderModule: Module = NoOpPosLinkInventorySyncCompletionRecorderModule,
) : ReusableTestModule() {
    override fun configure() {
        install(
            TestBrandsShopifyModuleImpl(
                extraSettings = extraSettings,
                useRealShopifyJwtAuthenticator = useRealShopifyJwtAuthenticator,
                entitiesModule = entitiesModule,
                inventorySyncCompletionRecorderModule = inventorySyncCompletionRecorderModule,
            ),
        )
    }
}

@TagProductArea(ProductArea.FAIRESYNC)
internal class TestBrandsShopifyModuleImpl(
    private val extraSettings: Set<ObjectSettingsCollectionDefinition>,
    private val useRealShopifyJwtAuthenticator: Boolean,
    private val entitiesModule: Module,
    private val inventorySyncCompletionRecorderModule: Module,
) : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<BrandsShopifyTestConfig>(TEST_CONFIG_NAME, TESTING)
        install(TestShopIntegrationCoreModule(SHOP_INTEGRATION_APP_NAME, config.web))
        bind<FaireApiConfig>().toInstance(config.faire_api)
        install(ConfigModule.create(SHOP_INTEGRATION_APP_NAME, config))
        install(FaireSyncSteadySyncModule(ContainerType.DEVELOPMENT))
        install(FactoryModuleBuilder().build(BrandsPosTester.AssistedInjectionFactory::class.java))

        configureModules()
        configureRootAppModules()
        configureFakes()
        configureSchemaValidatorSuppressions()

        binder().bindSettingsCollections(extraSettings)
    }

    private fun configureModules() {
        install(BatchOperationModule())
        install(DebugLoggingModule())
        install(RunningServiceModule<DebugLoggedTokenRefreshService>())
        install(FaireSyncIntegrationModule())
        install(ImageHasherModule)
        install(JobPublisherEntityListenerModule)
        install(MoneyModule)
        install(PosLinkPersistenceModule())
        install(PosShopDetailsListenerModule())
        install(PublishableEntityBackfillModule)
        install(OkHttpClientModule)
        install(BrandsShopifyCoreModule)
        install(BrandsShopifyEntitiesModule)
        install(ShopIntegrationExceptionsModule)
        install(ShopIntegrationShopifyCommonModule)
        install(ShopifyOrderPullListenerModule())
        install(ShopifyPosProductPersistenceModule())
        install(SqlDelightModule())
        install(entitiesModule)
        install(ShopIntegrationChangeTrackingModule())
        binder().newMultibinder<FaireOrderEventListener>()
        install(SingleEventConsumerModule.create<IntegrationFrontendReleaseEventConsumer>())
        install(TestProductOptionEventConsumingModule)
        install(InventoryServiceEventNoopModule)
        install(CoreProductInventoryIdempotenceModule)
        install(TestImageDownloadModule())
        install(TestDxApiModule())
        install(TestDxCloudApiModule())
        install(TestShopifySignatureValidationModule)
        install(
            object : PosSyncEventModule() {
                override fun configureListeners() {
                    bindAsynchronousEventListener().to<TestPosSyncEventListener>()
                }
            },
        )
    }

    private fun configureRootAppModules() {
        install(PosEntityListenerModule)
        install(PosEncodedJsonRecorderModule)
        install(PosLinkLifecycleModule())
        install(inventorySyncCompletionRecorderModule)
        install(ShopIntegrationWireCacheModule)
        install(ShopifyCommonSyncIntegrationModule())
        install(Modules.override(ShopIntegrationBrandsServiceClientModule).with(TestBrandsServiceClientDependenciesModule))
        install(Modules.override(ShopIntegrationCatalogsServiceClientModule).with(TestCatalogsServiceClientDependenciesModule))
        install(Modules.override(ShopIntegrationInventoryServiceClientModule).with(TestCatalogsInventoryServiceClientModule))
        bind<PosLinkRecoveredAccessNotifier>().to<PosLinkNotifier>()
    }

    private fun configureFakes() {
        bind<BrandFaireInternalClient>().to<FakeBrandFaireInternalClient>()
        bind<BrandWidgetClient>().to<FakeBrandWidgetClient>()
        bind<DxManager>().annotatedWith(ForShopifyImpersonationSurvey::class.java).to<DxManager>()
        multibind<ShopifyApiErrorListener>().to<ShopifyPosLinkAuthenticationFailureListener>()
        bind<ShopifyClient>().to<FakeShopifyClient>()
        bind(ShopifyServiceApi::class.java).to(FakeShopifyServiceApi::class.java)
        bind(ShopifyGraphQLApi::class.java).to(MockShopifyGraphQLApi::class.java)
        if (!useRealShopifyJwtAuthenticator) {
            bind<ShopifyJwtAuthenticator>().to<FakeShopifyJwtAuthenticator>()
        }
        bindSet<ResettableFake> { to<FakeShopifyClient>() }
        bindSet<ResettableFake> { to<ShopifyMerchantDataStores>() }
        bindSet<ResettableFake> { to<FakeShopifyInventoryService>() }

        bind<CoreInsiderBenefitService>().toInstance(NoOpCoreInsiderBenefitService)
        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindConstant(
                        type = object : TypeLiteral<Optional<RetailerToken>>() {},
                        providedValue = Optional.empty<RetailerToken>(),
                    )
                }
            },
        )
    }

    private fun configureSchemaValidatorSuppressions() {
        bindSet<IndexesOnTokensAreUniqueSuppression> {
            toInstance(IndexesOnTokensAreUniqueSuppression("brand_suggested_product_option_matches", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("debug_logged_tokens", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_addresses", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_brand_order_items", "idx_token"))
            toInstance(IndexesOnTokensAreUniqueSuppression("faire_brands", "idx__sync_setting__token"))
        }
        bindSet<NoLargeDataTypesSuppression> {
            toInstance(NoLargeDataTypesSuppression("brand_catalog_imports", "failure_json"))
            toInstance(NoLargeDataTypesSuppression("faire_brand_products", "description"))
            toInstance(NoLargeDataTypesSuppression("faire_order_items", "product_description"))
            toInstance(NoLargeDataTypesSuppression("pos_locations", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_order_items", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_orders", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_product_categories", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_product_options", "json"))
            toInstance(NoLargeDataTypesSuppression("pos_products", "json"))
            toInstance(NoLargeDataTypesSuppression("quickbooks_links", "access_token"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "adjustment"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "physical_count"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_changes", "transfer"))
            toInstance(NoLargeDataTypesSuppression("square_inventory_counts", "json"))
            toInstance(NoLargeDataTypesSuppression("shopify_custom_collections", "json"))
            toInstance(NoLargeDataTypesSuppression("shopify_collects", "json"))
        }

        bindSet<AllTablesHavePrimaryKeySuppression> {
            toInstance(AllTablesHavePrimaryKeySuppression("brand_catalog_import_product_tags"))
        }
        bindSet<UniqueIndexesAreProperlyNamedSuppression> {
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_link_default_user_infos", "idx_brand_link"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_product_matches", "idx_brand_link_id__product_id"))
            toInstance(UniqueIndexesAreProperlyNamedSuppression("brand_product_matches", "unq_pos_product_id"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "idx_square_id__pos_link_id",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression("pos_product_categories", "idx_square_id__pos_link_id"))
            toInstance(
                UniqueIndexesAreProperlyNamedSuppression(
                    tableName = "shopify_customer_matches",
                    indexName = "idx_retailer_token__brand_link_id",
                ),
            )
            toInstance(UniqueIndexesAreProperlyNamedSuppression("square_inventory_changes", "idx_unique_identifier"))
        }
        bindSet<IndexNamesListIncludedColumnsSuppression> {
            toInstance(IndexNamesListIncludedColumnsSuppression("batch_operation_items", "idx_batch_operation_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_inbound_application_links",
                    indexName = "unq_brand_inbound_application_oken",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("brand_link_default_user_infos", "idx_brand_link"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "brand_product_option_matches",
                    indexName = "unq_faire_option_id__pos_option_id__brand_link_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "idx_square_id__pos_link_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_product_categories",
                    indexName = "unq_square_catalog_items_pos_link_id_square_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "load_test_pos_products",
                    indexName = "unq_square_catalog_items_pos_link_id_square_id",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("pos_product_categories", "idx_square_id__pos_link_id"))
            toInstance(IndexNamesListIncludedColumnsSuppression("pos_product_options", "idx_catalog_item_id__pos_link_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "idx_external_id__retailer_link_id__is_current",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("product_option_matches", "idx_pos_item_variation_id"))
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "idx_pos_link_id__retailer_product_match_id",
                ),
            )
            toInstance(
                IndexNamesListIncludedColumnsSuppression(
                    tableName = "product_option_matches",
                    indexName = "unq_pos_item_variation_id__pos_link_id",
                ),
            )
            toInstance(IndexNamesListIncludedColumnsSuppression("square_inventory_changes", "idx_created_at"))
            toInstance(IndexNamesListIncludedColumnsSuppression("square_inventory_changes", "idx_unique_identifier"))
        }

        bindSet<NoRedundantIndexSuppression> {
            toInstance(NoRedundantIndexSuppression("brand_links", "idx_faire_brand_id"))
            toInstance(NoRedundantIndexSuppression("brand_order_issue_report_matches", "idx_brand_order_match_id"))
            toInstance(NoRedundantIndexSuppression("brand_order_matches", "idx_pos_order_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_matches", "idx_brand_link_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_option_matches", "idx_brand_link_id"))
            toInstance(NoRedundantIndexSuppression("brand_product_option_matches", "idx_faire_product_option_id"))
            toInstance(NoRedundantIndexSuppression("faire_addresses", "idx_token"))
            toInstance(NoRedundantIndexSuppression("faire_brands", "idx__sync_setting__token"))
            toInstance(NoRedundantIndexSuppression("faire_brand_order_items", "idx_brand_order_id"))
            toInstance(NoRedundantIndexSuppression("load_test_pos_product_option_prices", "idx_pos_product_option_id"))
            toInstance(NoRedundantIndexSuppression("pos_links", "idx_merchant_id_pos_type"))
            toInstance(NoRedundantIndexSuppression("product_option_matches", "idx_pos_item_variation_id"))
            toInstance(NoRedundantIndexSuppression("product_option_matches", "idx_retailer_link_id"))
            toInstance(NoRedundantIndexSuppression("task_runs", "idx_name"))
            toInstance(NoRedundantIndexSuppression("timestamp_iterators", "idx__set_at"))
        }
    }
    @Provides
    @Singleton
    @Named("getSummaryLongPollingTimeoutMillis")
    internal fun provideGetSummaryLongPollingTimeoutMillis(): Long = GET_SUMMARY_LONG_POLLING_TIMEOUT_MILLIS

    @Provides
    internal fun provideGraphQLKtorClient(
        clock: TestClock,
        fakeGraphQLKtorClient: FakeGraphQLKtorClient,
    ): GraphQLKtorClient {
        // Make sure Resilience4j isn't using real sleeps.
        RetryImpl.setSleepFunction { durationMs -> clock.advance(durationMs, TimeUnit.MILLISECONDS) }

        return fakeGraphQLKtorClient
    }
}
