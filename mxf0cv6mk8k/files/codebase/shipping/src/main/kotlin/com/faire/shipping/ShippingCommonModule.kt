package com.faire.shipping

import com.faire.backfila.client.BackfillModule
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.gson.GsonModule
import com.faire.core.machine_learning.CoreMachineLearningModule
import com.faire.core.machine_learning.xgboost.KnownShippingCostXGBoostModelConfigLoaderModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.data.provider.RedisBackedDataProviderLoaderModule
import com.faire.inference.features.InferenceFeatureStoreClientModule
import com.faire.inference.features.store.InferenceFeatureStoreModule
import com.faire.money.MoneyModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.admin.DataSeederServiceAuthModule
import com.faire.persistence.drift_heal.DriftHealModule
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.SAPIENT
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleRunnerModule
import com.faire.shipments.ShippingMigratingEntitiesModule
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.addresses.ShippingMigratingShippingAddressService
import com.faire.shipments.boosting.BrandTopShipFromAddressDataProvider
import com.faire.shipments.carriers.CarrierMessageService
import com.faire.shipments.carriers.RealCarrierMessageService
import com.faire.shipments.cost.ShippingCostExplainerModule
import com.faire.shipments.cost_prediction.CoreShippingCostEstimatorModule
import com.faire.shipments.cost_prediction.GenerateRatesAssistedShippingCostPredictionJobModule
import com.faire.shipments.cost_prediction.ShippingMigratingRatesAssistedShippingCostEstimator
import com.faire.shipments.cost_prediction.rate_based_estimates.RatesAssistedShippingCostEstimator
import com.faire.shipments.cost_prediction.rates_assisted_cost.OfflineRatesAssistedShippingCostPredictionRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineRatesAssistedShippingCostPredictionRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.OfflineModelEasyPostRatesRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.OnlineModelEasyPostRatesRule
import com.faire.shipments.factory.RealShipmentTrackingServiceFactory
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipments.insurance.executors.ForShipmentInsurancePurchasing
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder
import com.faire.shipments.modules.ShipmentsPlatformModule
import com.faire.shipments.modules.ShippingMigratingCommonModule
import com.faire.shipments.pickups.PickupsApiClient
import com.faire.shipments.pickups.ScheduledPickupServiceModule
import com.faire.shipments.service.EasyPostShippingService
import com.faire.shipments.service.RealShipmentService
import com.faire.shipments.service.RealShippingRateAdjuster
import com.faire.shipments.service.RealTransliterationService
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.service.ShippingRateAdjuster
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.service.TransliterationService
import com.faire.shipments.ship_with_faire.RealShipWithFaireRateFilterer
import com.faire.shipments.ship_with_faire.RealShipWithFaireRateSorter
import com.faire.shipments.ship_with_faire.RealShipWithFaireVisualsSetter
import com.faire.shipments.ship_with_faire.ShipWithFaireRateFilterer
import com.faire.shipments.ship_with_faire.ShipWithFaireRateSorter
import com.faire.shipments.ship_with_faire.ShipWithFaireServiceModule
import com.faire.shipments.ship_with_faire.ShipWithFaireVisualsSetter
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater
import com.faire.shipments.shipment_tracking.RealShipmentTrackerWriter
import com.faire.shipments.shipment_tracking.SapientShipmentTrackingUpdater
import com.faire.shipments.shipment_tracking.ShipmentTrackerWriter
import com.faire.shipments.shipment_tracking.ShipmentTrackingService
import com.faire.shipments.shipment_updates.RealShipmentAdvancer
import com.faire.shipments.shipment_updates.ShipmentAdvancer
import com.faire.shipments.shipping_rate.ShippingRateDataCollectionModule
import com.faire.shipments.ups_dap.RealUpsDapCarrierAccountService
import com.faire.shipping.backfills.drift_heal.DriftHealShippingService
import com.faire.shipping.backfills.easypost_rates.BoEasyPostRatesBackfillModule
import com.faire.shipping.backfills.ups_dap.UpsDapBlacklistFixBackfill
import com.faire.shipping.documents.actions.ShippingDocumentsActionsModule
import com.faire.shipping.ecl.ShippingEntityChangeLogModule
import com.faire.shipping.pallet_shipping.endpoint.brand_eligibility.PalletShippingBrandEligibilityActionsModule
import com.faire.shipping.pallet_shipping.endpoint.retailer_preferences.RetailerPalletPreferenceActionsModule
import com.faire.shipping.persistence.ShippingEntitiesModule
import com.faire.shipping.pickups.actions.ScheduledPickupActionsModule
import com.faire.shipping.shipment_issues.actions.ShipmentIssuesActionsModule
import com.faire.shipping.shipments.actions.ShipmentsActionsModule
import com.faire.shipping.shipping_profile.endpoint.ShippingProfileActionsModule
import com.faire.shipping.trackers.actions.ShipmentTrackerActionsModule
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.ShipmentDocumentVendorClientsModule
import com.faire.vendor.dhl.DhlPickupsApiClient
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingUpdater
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import com.faire.vendor.easypost.webhooks.AdminEasyPostWebhookAction
import com.faire.vendor.easypost.webhooks.EasyPostWebhookAction
import com.faire.vendor.fedex.FedExPickupsApiClient
import com.faire.vendor.sapient.api.RealSapientClient
import com.faire.vendor.sapient.api.SapientClient
import com.faire.vendor.sapient.shipment_tracking.RealSapientShipmentTrackingUpdater
import com.faire.vendor.sapient.shipment_tracking.SapientShipmentTrackingService
import com.faire.vendor.ups.UpsPickupsApiClient
import com.google.inject.Provides
import com.google.inject.multibindings.OptionalBinder
import jakarta.inject.Singleton
import misk.web.WebActionModule
import java.util.concurrent.ExecutorService

internal class ShippingCommonModule : KAbstractModule() {
    override fun configure() {
        install(object : GsonModule() {
            override fun configureGson() {
            }
        })

        install(DataSeederServiceAuthModule())
        install(ShippingEntityChangeLogModule)
        install(ShippingLocalizationModule)
        install(MoneyModule)
        install(ShippingRateDataCollectionModule)
        install(ShipmentsPlatformModule)
        install(ScheduledPickupActionsModule)
        install(RetailerPalletPreferenceActionsModule)
        install(PalletShippingBrandEligibilityActionsModule)
        install(ShipmentIssuesActionsModule)
        install(ShipmentsActionsModule)
        install(BoEasyPostRatesBackfillModule())
        install(BackfillModule.create<UpsDapBlacklistFixBackfill>())
        install(DriftHealModule(DriftHealShippingService.CONFIG))
        install(ShipmentTrackerActionsModule)
        install(ShippingDocumentsActionsModule)
        install(ShipmentDocumentVendorClientsModule)
        install(WebActionModule.create<EasyPostWebhookAction>())
        install(WebActionModule.create<AdminEasyPostWebhookAction>())
        install(ShippingProfileActionsModule)
        install(ShippingWireCacheModule)
        install(ShippingEntitiesModule)
        install(ShippingMigratingEntitiesModule)
        install(ShippingMigratingCommonModule)
        install(ShipWithFaireServiceModule)
        install(ScheduledPickupServiceModule)
        install(ShippingProducersModule)
        install(SqlDelightModule())
        install(ShippingEventsModule)
        install(ShippingCerGerPublishableEntitiesModule)
        install(ShippingJobsModule)
        install(ShippingTasksModule)
        install(InferenceFeatureStoreModule)
        install(RuleRunnerModule)
        install(FirehoseRecorderModule<RuleResultKinesisRecorder.RuleResultRecord, RuleResultKinesisRecorder>())
        install(CoreMachineLearningModule)
        install(KnownShippingCostXGBoostModelConfigLoaderModule)
        install(InferenceFeatureStoreClientModule)
        install(CoreShippingCostEstimatorModule)
        install(GenerateRatesAssistedShippingCostPredictionJobModule)
        install(ShippingCostExplainerModule)
        install(RedisBackedDataProviderLoaderModule())
        bindSet<RedisBackedDataProvider<*, *>> {
            to<BrandTopShipFromAddressDataProvider>()
        }
        OptionalBinder.newOptionalBinder(binder(), RatesAssistedShippingCostEstimator::class.java)
            .setBinding().to(ShippingMigratingRatesAssistedShippingCostEstimator::class.java)
        bind<ShippingAddressService>()
            .to<ShippingMigratingShippingAddressService>()
        bindSet<RatesAssistedShippingCostPredictionRule>(
            OfflineRatesAssistedShippingCostPredictionRule::class.java,
        ) {
            to<OfflineModelEasyPostRatesRule>()
        }
        bindSet<RatesAssistedShippingCostPredictionRule>(
            OnlineRatesAssistedShippingCostPredictionRule::class.java,
        ) {
            to<OnlineModelEasyPostRatesRule>()
        }

        install(FirehoseRecorderModule<ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord, ShipmentsVendorLogKinesisRecorder>())

        newMapBinder<ShipmentTrackingVendor, ShipmentTrackingService>().apply {
            addBinding(EASY_POST).to<EasyPostShipmentTrackingService>()
            addBinding(SAPIENT).to<SapientShipmentTrackingService>()
        }

        newMapBinder<ShipmentPickupCarrier, PickupsApiClient>().apply {
            addBinding(ShipmentPickupCarrier.UPS).to<UpsPickupsApiClient>()
            addBinding(ShipmentPickupCarrier.DHLEXPRESS).to<DhlPickupsApiClient>()
            addBinding(ShipmentPickupCarrier.FEDEX).to<FedExPickupsApiClient>()
        }

        bind<EasyPostShipmentTrackingApi>().to<RealEasyPostShipmentTrackingApi>()
        bind<ShipmentAdvancer>().to<RealShipmentAdvancer>()
        bind<EasyPostShippingClient>().to<RealEasyPostShippingClient>()
        bind<ShipmentTrackingServiceFactory>().to<RealShipmentTrackingServiceFactory>()
        bind<ShipmentTrackerWriter>().to<RealShipmentTrackerWriter>()
        bind<EasyPostShipmentTrackingUpdater>().to<RealEasyPostShipmentTrackingUpdater>()
        bind<SapientClient>().to<RealSapientClient>()
        bind<SapientShipmentTrackingUpdater>().to<RealSapientShipmentTrackingUpdater>()
        bind<UpsDapCarrierAccountService>().to<RealUpsDapCarrierAccountService>()
        bind<CarrierMessageService>().to<RealCarrierMessageService>()
        bind<ShipWithFaireRateFilterer>().to<RealShipWithFaireRateFilterer>()
        bind<ShipWithFaireRateSorter>().to<RealShipWithFaireRateSorter>()
        bind<ShipWithFaireVisualsSetter>().to<RealShipWithFaireVisualsSetter>()
        bind<TransliterationService>().to<RealTransliterationService>()
        bind<ShipmentService>().to<RealShipmentService>()
        bind<ShippingRateAdjuster>().to<RealShippingRateAdjuster>()
        bind<ShippingRateService>().to<EasyPostShippingService>()
    }

    @Provides
    @Singleton
    internal fun providesDisplayableEntityFinders():
        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
        return mutableSetOf()
    }

    @Provides
    @Singleton
    @ForShipmentInsurancePurchasing
    internal fun providesShipmentInsuranceExecutorService(
        faireExecutors: FaireExecutors,
        env: Env,
    ): ExecutorService {
        val executorName = "shipment-insurance-purchase-executor"

        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(executorName)
        } else {
            faireExecutors.newFixedThreadPool(
                executorServiceName = executorName,
                threadPoolSize = 16,
                maxThreadPoolQueueSize = 32,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
