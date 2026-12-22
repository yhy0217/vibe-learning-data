package com.faire.catalogs.products.localization.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.localization.jobs.DynamoKickStartProductLocalizationJob
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * On a product's first publish, queue translation work for the Dynamo-backed localization path.
 *
 * Mirrors [KickStartProductLocalizationLifecycleStateChangeListener] for the new framework. The
 * post-insert/post-update entity listener doesn't fire here because the lifecycle transition only
 * changes `states.lifecycleState`, not source text. The handler runs in its own job context so
 * the entity-driven source-locale resolver can hit the owning-brand cache without re-entering
 * Hibernate's auto-flush.
 *
 * Captures the publishing user's locale at publish time so the handler's resolver fallback chain
 * sees the same value it would have seen if invoked inline.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class KickStartDynamoProductLocalizationLifecycleStateChangeListener @Inject constructor(
    private val settings: Settings,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val jobPublisher: JobPublisher,
) : CatalogsProductLifecycleStateChangeListener {
    override fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (!settings.get(dbProduct.token, ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427)) return

        val currentUserLocaleKey = try {
            localeKeyProvider.get()
        } catch (_: Exception) {
            null
        }

        jobPublisher.publish(
            DynamoKickStartProductLocalizationJob(
                productToken = dbProduct.token,
                currentUserLocaleKey = currentUserLocaleKey,
            ),
        )
    }
}
