package com.faire.catalogs

import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.brands.invoices.BrandInvoiceItemEvent
import com.faire.catalogs.client.events.BrandInventoryAlertEvent
import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.catalogs.money.events.CatalogsCurrencyConversionRateEventConsumer
import com.faire.catalogs.persistence.events.AccountUserEventConsumer
import com.faire.catalogs.persistence.events.BrandLocalizedDataEventConsumer
import com.faire.catalogs.persistence.events.BrandMilestoneEventConsumer
import com.faire.catalogs.persistence.events.CatalogProductCreationEventConsumer
import com.faire.catalogs.persistence.events.CatalogProductOptionCreationEventConsumer
import com.faire.catalogs.persistence.events.InternalProductReviewEventConsumer
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoice
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoiceItem
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.persistence.replicated.events.BrandFairePlusDetailsEventConsumer
import com.faire.catalogs.persistence.replicated.events.CatalogBrandEventConsumer
import com.faire.catalogs.persistence.tax.events.ProductTaxProfileEventConsumer
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.taxonomy.events.TaxonomyTypeAttributeValueEventConsumer
import com.faire.catalogs.products.ProductCreationEvent
import com.faire.catalogs.products.ProductCreationSourceEvent
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.catalogs.products.ProductOptionCreationEvent
import com.faire.catalogs.products.ProductOptionCreationSourceEvent
import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.catalogs.products.ProductTaxonomyChangeEvent
import com.faire.catalogs.products.ProductUpdateSourceEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.catalogs.replication.events.BrandCatalogLocaleEventConsumer
import com.faire.catalogs.replication.events.ProductSwatchDismissedEventConsumer
import com.faire.catalogs.replication.events.ShopPreferencesEventConsumer
import com.faire.catalogs.replication.events.TaxonomyAttributeLocalizedDataEventConsumer
import com.faire.catalogs.replication.events.TaxonomyAttributeValueLocalizedDataEventConsumer
import com.faire.catalogs.replication.events.TaxonomyTypeLocalizedDataEventConsumer
import com.faire.catalogs.replication.events.WebBridgeImportJobEventConsumer
import com.faire.catalogs.replication.events.WebBridgeImportJobItemEventConsumer
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.catalogs.taxonomy.ProductVariationMapEntryAttributeEvent
import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.logging.proto.ProductArea
import com.faire.products.ProductCertificationEvent
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.users.UserEvent
import com.google.inject.AbstractModule

/**
 * Guice module that binds event consumers and publishers for the catalogs products persistence layer.
 * All event consumers are internal to the persistence module and bound here.
 * Event publishers for events published from persistence entities are also bound here.
 */
object CatalogsProductsPersistenceEventsModule : AbstractModule() {
    override fun configure() {
        // Event publishers for events published from persistence entities
        install(EventPublisherModule.create<ProductOptionCreationEvent>())
        install(EventPublisherModule.create<ProductOptionCreationSourceEvent>())
        install(EventPublisherModule.create<ProductCreationEvent>())
        install(EventPublisherModule.create<ProductCreationSourceEvent>())
        install(EventPublisherModule.create<ProductUpdateSourceEvent>())
        install(EventPublisherModule.create<ProductVariationMapEvent>())
        install(EventPublisherModule.create<ProductOrderabilityCountsEvent>())
        install(EventPublisherModule.create<ProductVariationMapEntryAttributeEvent>())
        install(EventPublisherModule.create<ProductTaxonomyAttributeValueLocalizedDataEvent>())
        install(EventPublisherModule.create<ProductVariationMapEntryValueAttributeValueEvent>())
        install(EventPublisherModule.create<ProductCertificationEvent>())
        install(EventPublisherModule.create<BrandProductTagEvent>())
        install(EventPublisherModule.create<BrandProductTagRelationEvent>())
        install(EventPublisherModule.create<ProductTaxonomyChangeEvent>())
        install(EventPublisherModule.create<ProductGeoRestrictionEvent>())
        install(EventPublisherModule.create<ProductLeadTimeEvent>())
        install(EventPublisherModule.create<ProductPrepackSettingsEvent>())
        install(EventPublisherModule.create<ProductOptionFulfillmentPreferencesEvent>())
        install(EventPublisherModule.create<ProductOptionFulfillmentStrategyEvent>())
        install(EventPublisherModule.create<BrandInventoryAlertEvent>())

        // Batch event consumers
        install(BatchEventConsumerModule.create<InternalProductReviewEventConsumer>())
        install(BatchEventConsumerModule.create<BrandLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ImageEventConsumer>(batchSize = 50))
        install(BatchEventConsumerModule.create<BrandFairePlusDetailsEventConsumer>(batchSize = 100))

        // Single event consumers
        install(SingleEventConsumerModule.create<AccountUserEventConsumer>())
        install(SingleEventConsumerModule.create<ShopPreferencesEventConsumer>())
        install(SingleEventConsumerModule.create<CatalogsCurrencyConversionRateEventConsumer>(batchSize = 4000))
        install(SingleEventConsumerModule.create<CatalogProductCreationEventConsumer>())
        install(SingleEventConsumerModule.create<CatalogProductOptionCreationEventConsumer>())
        install(SingleEventConsumerModule.create<BrandMilestoneEventConsumer>())
        install(SingleEventConsumerModule.create<ProductTaxProfileEventConsumer>())
        install(SingleEventConsumerModule.create<TaxonomyTypeAttributeValueEventConsumer>())
        install(SingleEventConsumerModule.create<BrandCatalogLocaleEventConsumer>())
        install(SingleEventConsumerModule.create<ProductSwatchDismissedEventConsumer>())
        install(SingleEventConsumerModule.create<TaxonomyAttributeLocalizedDataEventConsumer>())
        install(SingleEventConsumerModule.create<TaxonomyAttributeValueLocalizedDataEventConsumer>())
        install(SingleEventConsumerModule.create<TaxonomyTypeLocalizedDataEventConsumer>())
        install(SingleEventConsumerModule.create<WebBridgeImportJobEventConsumer>())
        install(SingleEventConsumerModule.create<WebBridgeImportJobItemEventConsumer>())

        install(SingleEventConsumerModule.create<CatalogBrandEventConsumer>())
        install(
            SingleEventConsumerModule.create<ExposedReplicatedEntityEventConsumer<DbCatalogUser, UserEvent>>(
                productArea = ProductArea.USERS,
            ),
        )
        install(
            SingleEventConsumerModule.create<
                ExposedReplicatedEntityEventConsumer<DbCatalogTaxonomyType, TaxonomyTypeEvent>,
                >(
                productArea = ProductArea.TAXONOMY,
            ),
        )
        install(
            SingleEventConsumerModule
                .create<ExposedReplicatedEntityEventConsumer<DbCatalogTaxonomyAttribute, TaxonomyAttributeEvent>>(
                    productArea = ProductArea.TAXONOMY,
                ),
        )
        install(
            SingleEventConsumerModule
                .create<
                    ExposedReplicatedEntityEventConsumer<
                        DbCatalogTaxonomyAttributeValue,
                        TaxonomyAttributeValueEvent,
                        >,
                    >(
                    productArea = ProductArea.TAXONOMY,
                ),
        )
        install(
            SingleEventConsumerModule.create<
                ExposedReplicatedEntityEventConsumer<DbCatalogBrandInvoice, BrandInvoiceEvent>,
                >(
                productArea = ProductArea.BRAND_INVOICES,
            ),
        )
        install(
            SingleEventConsumerModule.create<
                ExposedReplicatedEntityEventConsumer<
                    DbCatalogBrandInvoiceItem,
                    BrandInvoiceItemEvent,
                    >,
                >(
                productArea = ProductArea.BRAND_INVOICES,
            ),
        )
    }
}
