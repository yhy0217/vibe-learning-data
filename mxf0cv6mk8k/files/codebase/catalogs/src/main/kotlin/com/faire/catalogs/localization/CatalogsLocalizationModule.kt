package com.faire.catalogs.localization

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.CatalogsLocaleKeyProviderDetails
import com.faire.catalogs.localization.backfill.CatalogProductCustomizationUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogProductInformationUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogProductUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogProductVariationMapEntryUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogProductVariationMapEntryValueUserTranslationsToDynamoBackfill
import com.faire.catalogs.localization.backfill.CatalogsConvertEntityLocalizableIdToTokenBackfill
import com.faire.catalogs.localization.backfill.CatalogsEntitiesLocalizationModule
import com.faire.catalogs.localization.backfill.OverrideCatalogTranslationBackfill
import com.faire.catalogs.localization.backfill.WipeBrandProductDynamoTranslationsBackfill
import com.faire.catalogs.localization.events.CatalogsDeleteBrandTranslationOverridesEventConsumer
import com.faire.catalogs.localization.events.CatalogsOnDemandTranslationEventConsumer
import com.faire.catalogs.localization.events.CatalogsTranslationCompletedEventConsumer
import com.faire.catalogs.localization.jobs.CatalogsOnDemandTranslationRefinementJob
import com.faire.catalogs.localization.jobs.CatalogsUpdateMachineTranslatedEnglishFieldJob
import com.faire.catalogs.localization.jobs.CatalogsWriteOnDemandTranslationJob
import com.faire.catalogs.localization.jobs.DeleteProductTranslationOverridesForProductAndLocaleJob
import com.faire.catalogs.localization.service.CatalogsCurrencyLocaleKeyProvider
import com.faire.catalogs.localization.service.CatalogsDynamoLocalizationSourceLocaleResolver
import com.faire.catalogs.localization.service.CatalogsProductLocalizationKeyIndexStore
import com.faire.catalogs.localization.service.OnDemandTranslationRefinementAttemptMarkers
import com.faire.catalogs.localization.service.RedisOnDemandTranslationRefinementAttemptMarkers
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.common.TokenType
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.localization.LocaleKeyProviderDetails
import com.faire.core.localization.PopulateLocalizableStringIdsBackfillModule
import com.faire.core.localization.RealDateFormatter
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUser
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.DateFormatter
import com.faire.localization.DynamoLocalizationIndexStores
import com.faire.localization.DynamoLocalizationSourceLocaleResolver
import com.faire.localization.LocalizationKeyIndexStore
import com.faire.localization.bindDynamoLocalizationEnabledReadGate
import com.faire.localization.bindDynamoLocalizationSettingsReadGate
import com.faire.localization.bindDynamoLocalizationSettingsWriteGate
import com.faire.translator.client.LocalizableStringWriteModule
import com.faire.translator.client.LocalizationOverrideWriteModule
import com.google.inject.multibindings.MapBinder
import com.google.inject.multibindings.OptionalBinder
import misk.scope.ActionScopedProviderModule

private const val REFINEMENT_MAX_ATTEMPTS = 5

object CatalogsLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsEntitiesLocalizationModule)
        install(StringTranslatorModule)
        install(MachineTranslatedFieldModule)
        install(LocalizableStringWriteModule)
        install(LocalizationOverrideWriteModule)
        install(PopulateLocalizableStringIdsBackfillModule)

        bind<DateFormatter>().to<RealDateFormatter>()
        bind<DateFormatter.Factory>().to<RealDateFormatter.Factory>()

        bind<OnDemandTranslationRefinementAttemptMarkers>().to<RedisOnDemandTranslationRefinementAttemptMarkers>()

        bind<LocaleKeyProviderDetails>().to<CatalogsLocaleKeyProviderDetails>()

        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    typeLiteral<CurrencyLocaleKey>(),
                    CatalogsCurrencyLocaleKeyProvider::class,
                    CurrentUser::class.java,
                )
            }
        })

        install(BackfillModule.create<CatalogsConvertEntityLocalizableIdToTokenBackfill>())
        install(BackfillModule.create<OverrideCatalogTranslationBackfill>())

        install(BackfillModule.create<CatalogProductUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<CatalogProductCustomizationUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<CatalogProductInformationUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<CatalogProductVariationMapEntryUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<CatalogProductVariationMapEntryValueUserTranslationsToDynamoBackfill>())
        install(BackfillModule.create<WipeBrandProductDynamoTranslationsBackfill>())

        install(
            AmazonSqsQueueConfig
                .builder<DeleteProductTranslationOverridesForProductAndLocaleJob>()
                .queueName("delete-product-translation-overrides-for-product")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<DeleteProductTranslationOverridesForProductAndLocaleJobHandler>()
                .buildModule(),
        )

        install(BatchEventConsumerModule.create<CatalogsDeleteBrandTranslationOverridesEventConsumer>())

        install(BatchEventConsumerModule.create<CatalogsOnDemandTranslationEventConsumer>())
        install(
            AmazonSqsQueueConfig
                .builder<CatalogsWriteOnDemandTranslationJob>()
                .queueName("catalogs-write-on-demand-translation")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CatalogsWriteOnDemandTranslationJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<CatalogsOnDemandTranslationRefinementJob>()
                .queueName("catalogs-on-demand-translation-refinement")
                .jobPriority(JobPriority.LOW)
                .maxAttempts(REFINEMENT_MAX_ATTEMPTS)
                .handlerClass<CatalogsOnDemandTranslationRefinementJobHandler>()
                .buildModule(),
        )

        install(BatchEventConsumerModule.create<CatalogsTranslationCompletedEventConsumer>())
        install(
            AmazonSqsQueueConfig
                .builder<CatalogsUpdateMachineTranslatedEnglishFieldJob>()
                .queueName("catalogs-update-machine-translated-english-field")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CatalogsUpdateMachineTranslatedEnglishFieldJobHandler>()
                .buildModule(),
        )

        binder().bindDynamoLocalizationEnabledReadGate(TokenType.PRODUCT)
        binder().bindDynamoLocalizationSettingsReadGate(
            TokenType.TAXONOMY_TYPE,
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130,
        )
        binder().bindDynamoLocalizationSettingsReadGate(
            TokenType.TAXONOMY_ATTRIBUTE,
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
        )

        binder().bindDynamoLocalizationSettingsWriteGate(
            TokenType.PRODUCT,
            CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427,
        )

        MapBinder.newMapBinder(
            binder(),
            typeLiteral<TokenType>(),
            typeLiteral<LocalizationKeyIndexStore<*>>(),
            DynamoLocalizationIndexStores::class.java,
        )
            .addBinding(TokenType.PRODUCT)
            .to<CatalogsProductLocalizationKeyIndexStore>()

        OptionalBinder.newOptionalBinder(binder(), DynamoLocalizationSourceLocaleResolver::class.java)
            .setBinding()
            .to<CatalogsDynamoLocalizationSourceLocaleResolver>()
    }
}
