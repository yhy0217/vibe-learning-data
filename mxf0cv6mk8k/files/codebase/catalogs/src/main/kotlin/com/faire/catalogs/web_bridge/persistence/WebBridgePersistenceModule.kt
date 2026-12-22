package com.faire.catalogs.web_bridge.persistence

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProduct
import com.faire.catalogs.web_bridge.persistence.events.WebBridgeRunEventConsumer
import com.faire.catalogs.web_bridge.persistence.events.WebBridgeSkippedProductEventConsumer
import com.faire.catalogs.web_bridge.service.WebBridgeImportJobItemEntityListener
import com.faire.catalogs.web_bridge.service.WebBridgeRunEntityListener
import com.faire.catalogs.web_bridge.service.WebBridgeSkippedProductEntityListener
import com.faire.core.event.SingleEventConsumerModule
import com.faire.persistence.DbEntity
import com.faire.persistence.HibernateModule
import com.faire.persistence.inject.AbstractEntitiesModule
import org.hibernate.event.spi.EventType
import kotlin.reflect.KClass

/**
 * Guice module for catalogs-web-bridge persistence components.
 *
 * Installs:
 * - Entity registration for [DbCatalogWebBridgeRun] and [DbCatalogWebBridgeSkippedProduct]
 * - Event consumers for replicating run and skipped product state
 * - Hibernate entity listener for triggering ES index updates
 */
object WebBridgePersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogWebBridgeRun::class,
        DbCatalogWebBridgeSkippedProduct::class,
    )

    override fun configureOther() {
        install(SingleEventConsumerModule.create<WebBridgeRunEventConsumer>())
        install(SingleEventConsumerModule.create<WebBridgeSkippedProductEventConsumer>())

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<WebBridgeRunEntityListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
                bindListener<WebBridgeImportJobItemEntityListener>(EventType.POST_UPDATE)
                bindListener<WebBridgeSkippedProductEntityListener>(EventType.POST_INSERT)
            }
        })
    }
}
