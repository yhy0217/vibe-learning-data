// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.TokenType
import com.faire.core.cache.WireCacheEntityModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.entity_version.child_entity.forUniqueToken
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.BackendProductsPersistenceSettings.MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.product.DbBackendProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig
import com.faire.product.DbBackendProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig
import com.faire.product.fulfillment.BackendProductOptionFulfillmentPreferencesEventConsumer
import com.faire.product.fulfillment.BackendProductOptionFulfillmentStrategyEventConsumer
import com.faire.product.fulfillment.DbBackendProductOptionFulfillmentPreferences
import com.faire.product.fulfillment.DbBackendProductOptionFulfillmentStrategy
import com.faire.product.references.ProductReferenceEntitiesModule
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.ProductBasedCollectionLocalizedDataEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.products.ProductRelativePositionEvent
import com.faire.products.ProductSwatchDismissedEvent
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import kotlin.reflect.KClass

internal object ProductEntitiesModule : AbstractEntitiesModule() {
    override val childPackageModules: Set<AbstractEntitiesModule> = setOf(
        ProductReferenceEntitiesModule,
    )

    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBackendProduct::class,
        DbBackendProduct.DbLocalizedData::class,
        DbBackendProductCustomization::class,
        DbBackendProductCustomization.DbLocalizedData::class,
        DbBackendProductCustomizationAllowedValue::class,
        DbBackendProductCustomizationAllowedValue.DbLocalizedData::class,
        DbBackendProductCustomizationAdditionalChargeAmount::class,
        DbBackendProductOptionVariation::class,
        DbBackendProductOrderabilityCounts::class,
        DbBackendProductTesterPrice::class,
        DbBackendProductVariationMap::class,
        DbBackendProductVariationMapEntry::class,
        DbBackendProductVariationMapEntry.DbLocalizedData::class,
        DbBackendProductVariationMapEntryValue::class,
        DbBackendProductVariationMapEntryValue.DbLocalizedData::class,
        DbProductCreationSource::class,
        DbProductInformation::class,
        DbProductInformation.DbLocalizedData::class,
        DbBackendProductOptionTaxProfile::class,
        DbBackendProductOptionAvalaraTaxCode::class,
        DbBackendTaxonomyTypeAvalaraTaxCode::class,
        DbProductTaxProfile::class,
        DbProductTaxProfileEntry::class,
        DbProductLastUpdateSource::class,

        DbBackendProductOption::class,
        DbProductOptionCreationSource::class,
        DbBackendProductOptionPrice::class,
        DbBackendProductOptionFulfillmentStrategy::class,
        DbBackendProductOptionFulfillmentPreferences::class,
        DbProductSwatchPromotionBannerDismissed::class,
        DbBackendProductCertification::class,
        DbBackendProductGeoRestriction::class,
        DbBackendProductLeadTime::class,
        DbBackendProductPrepackSettings::class,
        DbBackendProductOptionFulfillmentStrategy::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.PRODUCT to DbBackendProduct::class,
        TokenType.PRODUCT_CUSTOMIZATION to DbBackendProductCustomization::class,
        TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE to DbBackendProductCustomizationAllowedValue::class,
        TokenType.PRODUCT_OPTION to DbBackendProductOption::class,
    )

    override fun configureOther() {
        install(WireCacheEntityModule.create<Product, DbBackendProduct>())
        install(WireCacheEntityModule.create<ProductOption, DbBackendProductOption>())

        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbBackendProduct>(
                throttleWindowSetting = MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
            bindBumpConfig<DbBackendProductOption>(
                throttleWindowSetting = MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
            bindBumpConfig<DbBackendProductCustomization>(
                throttleWindowSetting = MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken(alternateAliases = setOf("mutable_product_customizations"))

            bindBumpConfig<DbBackendProductVariationMap>(
                throttleWindowSetting = MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .toInstance(VariationMapOutOfBandParentEntityBumpConfig)
            bindBumpConfig<DbBackendProductVariationMapEntry>(
                throttleWindowSetting = MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .toInstance(VariationMapEntryOutOfBandParentEntityBumpConfig)
        }

        install(EventPublisherModule.create<ProductRelativePositionEvent>())

        install(SingleEventConsumerModule.create<ProductLastUpdateSourceEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductCustomizationEventConsumer>(batchSize = 100))

        install(BatchEventConsumerModule.create<BackendProductVariationMapEventConsumer>())
        install(
            AmazonSqsQueueConfig
                .builder<BackendFetchVariationMapLocalizedDataJob>()
                .queueName("fetch-variation-map-localized-data")
                .handlerClass<BackendFetchVariationMapLocalizedDataJobHandler>()
                .defaultConsumerCount(25)
                .buildModule(),
        )

        install(BatchEventConsumerModule.create<BackendProductOrderabilityCountsEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductVariationMapEntryAttributeEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductVariationMapEntryValueAttributeValueEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductLocalizedDataEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<ProductTaxonomyAttributeValueLocalizedDataEventConsumer>(batchSize = 1000))
        install(BatchEventConsumerModule.create<ProductInformationEventConsumer>(batchSize = 100))
        install(ProductCreationSourceEventConsumersModule)
        install(SingleEventConsumerModule.create<BackendProductOptionTaxProfileEventConsumer>())
        install(SingleEventConsumerModule.create<BackendProductOptionAvalaraTaxCodeEventConsumer>())
        install(SingleEventConsumerModule.create<BackendTaxonomyTypeAvalaraTaxCodeEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentStrategyEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentPreferencesEventConsumer>())
        install(BatchEventConsumerModule.create<ProductTaxonomyAttributeValueEventConsumer>())

        install(SingleEventConsumerModule.create<BackendProductPrepackSettingsEventConsumer>())
        install(BatchEventConsumerModule.create<BackendProductLeadTimeEventConsumer>())
        install(ProductCertificationEventConsumerModule)
        install(BatchEventConsumerModule.create<BackendProductGeoRestrictionEventConsumer>())

        install(EventPublisherModule.create<ProductBasedCollectionEvent>())
        install(EventPublisherModule.create<ProductBasedCollectionLocalizedDataEvent>())
        install(EventPublisherModule.create<ProductOptionPriceViolationEvent>())
        install(EventPublisherModule.create<ProductSwatchDismissedEvent>())
        install(ProductTaxProfileEventPublisherModule)
    }
}
