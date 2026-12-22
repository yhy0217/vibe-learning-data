package com.faire.catalogs

import com.faire.catalogs.images.CatalogsImagesPersistenceModule
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryProductReferenceFetcher
import com.faire.catalogs.inventory.api.ProductOptionTokenFetcher
import com.faire.catalogs.inventory.persistence.entities.ProductOptionInventoryEntitiesModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePosition
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditFilterResolution
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProduct
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetrics
import com.faire.catalogs.persistence.entities.DbCatalogPhysicalMeasurements
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSource
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmount
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSource
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation
import com.faire.catalogs.persistence.entities.DbCatalogProductOrderabilityCounts
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.entities.DbCatalogProductSwatchPromotionBannerDismissed
import com.faire.catalogs.persistence.entities.DbCatalogProductTemplate
import com.faire.catalogs.persistence.entities.DbCatalogProductTesterPrice
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValueImageJoin
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentPreferences
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestriction
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.product_based_collections.entities.CatalogsProductBasedCollectionEntitiesModule
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.catalogs.persistence.replicated.entities.DbBrandCatalogLocale
import com.faire.catalogs.persistence.replicated.entities.DbCatalogAccountUser
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetails
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoice
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoiceItem
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestone
import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRate
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReview
import com.faire.catalogs.persistence.replicated.entities.DbCatalogKnownTariffCode
import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOption
import com.faire.catalogs.persistence.replicated.entities.DbCatalogShopPreferences
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.persistence.replicated.entities.DbCatalogWebBridgeImportJob
import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.persistence.service.CatalogProductOptionTokenFetcher
import com.faire.catalogs.persistence.service.ProjectedImageParentFinder
import com.faire.catalogs.persistence.service.RealInventoryProductOptionReferenceFetcher
import com.faire.catalogs.persistence.service.RealInventoryProductReferenceFetcher
import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbAmtccProcessedFile
import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfile
import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfileEntry
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSource
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationAttributeOptimisticLocks
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue
import com.faire.catalogs.persistence.translations.entities.CatalogTranslationEntitiesModule
import com.faire.catalogs.settings.CatalogsPersistenceSettings.CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.dataimport.BlockWritesToImportedEntitiesModule
import com.faire.core.event.PublishableEntityModule
import com.faire.core.event.replication.BlockUpdatingReplicatedEntitiesModule
import com.faire.entity_version.child_entity.forUniqueToken
import com.faire.entity_version.images.isAllowedForImageParentVersionBumping
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.SlugAdaptersModule
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import kotlin.reflect.KClass

object CatalogsProductsPersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbAdminRestockNotification::class,
        DbAmtccProcessedFile::class,
        DbBrandCatalogLocale::class,
        DbBulkEditFilterResolution::class,
        DbBulkEditorView::class,
        DbCatalogAccountUser::class,
        DbCatalogAdminDelistedProduct::class,
        DbCatalogProductRelativePosition::class,
        DbCatalogBrand::class,
        DbCatalogBrand.DbLocalizedData::class,
        DbCatalogBrandFairePlusDetails::class,
        DbCatalogBrandInvoice::class,
        DbCatalogBrandInvoiceItem::class,
        DbCatalogBrandMilestone::class,
        DbCatalogCurrencyConversionRate::class,
        DbCatalogEventSubscription::class,
        DbCatalogEventSubscriptionsMetrics::class,
        DbCatalogImage::class,
        DbCatalogPhysicalMeasurements::class,
        DbCatalogPreorderSyncClassifiedProductOption::class,
        DbProductGeoRestriction::class,
        DbProductLeadTime::class,
        DbProductReference::class,
        DbCatalogProduct::class,
        DbCatalogProductCollection::class,
        DbCatalogProductCollection.DbLocalizedData::class,
        DbCatalogProductCollectionItem::class,
        DbCatalogProductPrepackSettings::class,
        DbCatalogProductCreationSource::class,
        DbCatalogProductCustomization::class,
        DbCatalogProductCustomization.DbLocalizedData::class,
        DbCatalogProductCustomizationAllowedValue::class,
        DbCatalogProductCustomizationAllowedValue.DbLocalizedData::class,
        DbCatalogProductCustomizationAdditionalChargeAmount::class,
        DbCatalogProductDormantStatus::class,
        DbCatalogProductImageJoin::class,
        DbCatalogProductInformation::class,
        DbCatalogProductInformation.DbLocalizedData::class,
        DbCatalogProductInventorySignals::class,
        DbProductInventoryStatusTransition::class,
        DbCatalogProductOption::class,
        DbCatalogProductOptionCreationSource::class,
        DbCatalogProductOptionFulfillmentBarcode::class,
        DbCatalogProductOptionFulfillmentPreferences::class,
        DbCatalogProductOptionFulfillmentStrategy::class,
        DbCatalogProductOptionGmv::class,
        DbCatalogProductOptionUnitsSold::class,
        DbCatalogProductOptionImageJoin::class,
        DbCatalogProductOptionInventorySignals::class,
        DbCatalogProductOptionPrice::class,
        DbCatalogProductOptionTaxProfile::class,
        DbCatalogProductOrderabilityCounts::class,
        DbCatalogProductPublishReadiness::class,
        DbCatalogProductSwatchPromotionBannerDismissed::class,
        DbCatalogProductTaxonomyAttributeValue::class,
        DbCatalogProductTaxonomyAttributeValue.DbLocalizedData::class,
        DbCatalogProductTesterPrice::class,
        DbCatalogProduct.DbLocalizedData::class,
        DbCatalogProductTaxProfile::class,
        DbCatalogProductTaxProfileEntry::class,
        DbCatalogProductTaxonomyTypeSource::class,
        DbCatalogProductVariationMap::class,
        DbCatalogProductVariationMapEntry::class,
        DbCatalogProductVariationMapEntry.DbLocalizedData::class,
        DbCatalogProductVariationMapEntryValue::class,
        DbCatalogProductVariationMapEntryValueImageJoin::class,
        DbCatalogProductVariationMapEntryValue.DbLocalizedData::class,
        DbCatalogProductOptionVariation::class,
        DbCatalogKnownTariffCode::class,
        DbCatalogShopPreferences::class,
        DbCatalogTaxonomyType::class,
        DbCatalogTaxonomyType.DbLocalizedData::class,
        DbCatalogUser::class,
        DbCatalogTaxonomyAttribute::class,
        DbCatalogTaxonomyAttribute.DbLocalizedData::class,
        DbCatalogTaxonomyAttributeValue::class,
        DbCatalogProductVariationMapEntryAttribute::class,
        DbCatalogProductVariationMapEntryValueAttributeValue::class,
        DbCatalogProductVariationAttributeOptimisticLocks::class,
        DbCatalogTaxonomyAttributeValue.DbLocalizedData::class,
        DbCatalogTaxonomyTypeAttributeValue::class,
        DbCatalogBrandProductTag::class,
        DbCatalogBrandProductTagRelation::class,
        DbCatalogProductTemplate::class,
        DbCatalogWebBridgeImportJob::class,
        DbCatalogWebBridgeImportJobItem::class,
        DbCatalogInternalProductReview::class,
        DbProductCertification::class,
        DbProductOptionAvalaraTaxCode::class,
        DbTaxonomyTypeAvalaraTaxCode::class,
        DbCatalogProductOptionPurchasabilityTracking::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.BRAND to DbCatalogBrand::class,
        TokenType.IMAGE to DbCatalogImage::class,
        TokenType.PRODUCT to DbCatalogProduct::class,
        TokenType.PRODUCT_CUSTOMIZATION to DbCatalogProductCustomization::class,
        TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE to DbCatalogProductCustomizationAllowedValue::class,
        TokenType.PRODUCT_OPTION to DbCatalogProductOption::class,
        TokenType.TAXONOMY_TYPE to DbCatalogTaxonomyType::class,
        TokenType.TAXONOMY_ATTRIBUTE_VALUE to DbCatalogTaxonomyAttributeValue::class,
        TokenType.USER to DbCatalogUser::class,
        TokenType.BRAND_PRODUCT_TAG to DbCatalogBrandProductTag::class,
        TokenType.PRODUCT_TEMPLATE to DbCatalogProductTemplate::class,
        TokenType.WEB_BRIDGE_IMPORT_JOB to DbCatalogWebBridgeImportJob::class,
        TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM to DbCatalogWebBridgeImportJobItem::class,
    )

    override fun configureOther() {
        install(CoreProductsPersistenceModule)
        install(CatalogsImagesPersistenceModule)
        install(CatalogTranslationEntitiesModule)
        install(ProductOptionInventoryEntitiesModule)
        install(InventoryQuantityAdaptersModule)
        install(SlugAdaptersModule)

        install(PublishableEntityModule<DbCatalogProduct>())
        install(PublishableEntityModule<DbCatalogProduct.DbLocalizedData>())
        install(PublishableEntityModule<DbCatalogProductCreationSource>())
        install(PublishableEntityModule<DbCatalogProductOptionCreationSource>())
        install(PublishableEntityModule<DbCatalogProductOptionFulfillmentPreferences>())
        install(PublishableEntityModule<DbCatalogProductOption>())
        install(PublishableEntityModule<DbCatalogProductInformation>())
        install(PublishableEntityModule<DbCatalogProductCustomization>())
        install(PublishableEntityModule<DbCatalogProductTaxonomyTypeSource>())
        install(PublishableEntityModule<DbCatalogProductTaxonomyAttributeValue>())
        install(PublishableEntityModule<DbCatalogProductTaxonomyAttributeValue.DbLocalizedData>())
        install(PublishableEntityModule<DbCatalogProductOptionTaxProfile>())
        install(PublishableEntityModule<DbCatalogProductVariationMap>())
        install(PublishableEntityModule<DbCatalogProductVariationMapEntryAttribute>())
        install(PublishableEntityModule<DbCatalogProductCollection>())
        install(PublishableEntityModule<DbCatalogProductCollection.DbLocalizedData>())
        install(PublishableEntityModule<DbCatalogBrandProductTag>())
        install(PublishableEntityModule<DbCatalogBrandProductTagRelation>())
        install(PublishableEntityModule<DbCatalogProductOptionPurchasabilityTracking>())
        install(PublishableEntityModule<DbProductLeadTime>())
        install(PublishableEntityModule<DbProductOptionAvalaraTaxCode>())
        install(PublishableEntityModule<DbTaxonomyTypeAvalaraTaxCode>())

        install(CatalogsProductBasedCollectionEntitiesModule)

        install(BlockUpdatingReplicatedEntitiesModule)
        install(BlockWritesToImportedEntitiesModule)

        bind<InventoryProductReferenceFetcher>().to<RealInventoryProductReferenceFetcher>()
        bind<InventoryProductOptionReferenceFetcher>().to<RealInventoryProductOptionReferenceFetcher>()
        bind<ProductOptionTokenFetcher>().to<CatalogProductOptionTokenFetcher>()

        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbCatalogProduct>(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW)
                .forUniqueToken()
            bindBumpConfig<DbCatalogProductOption>(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW)
                .forUniqueToken()
            bindBumpConfig<DbCatalogProductCustomization>(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW)
                .forUniqueToken()

            bindBumpConfig<DbCatalogProductVariationMap>(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW)
                .toInstance(VariationMapOutOfBandParentEntityBumpConfig)
            bindBumpConfig<DbCatalogProductVariationMapEntry>(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW)
                .toInstance(VariationMapEntryOutOfBandParentEntityBumpConfig)
        }
    }

    @Provides
    @Singleton
    internal fun providesDisplayableEntityFinders(
        projectedImageParentFinders: Set<ProjectedImageParentFinder>,
    ): Set<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> = projectedImageParentFinders

    @Provides
    @Singleton
    internal fun providesProjectedImageParentFinders(
        dbEntities: Set<Class<out DbEntity>>,
    ): Set<ProjectedImageParentFinder> {
        return dbEntities
            .filter { it.kotlin.isAllowedForImageParentVersionBumping() }
            .mapToSet { entityClass ->
                @Suppress("UNCHECKED_CAST")
                val displayableClass = entityClass as Class<DbDisplayableEntity<DbImageEntity>>
                ProjectedImageParentFinder.create(displayableClass.kotlin)
            }
    }
}
