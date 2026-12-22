package com.faire.catalogs.products.search.listeners.service

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePosition
import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProduct
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionItem
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityIssue
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReview
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexRefreshScheduler
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.getChangedPropertyNames
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

/**
 * Hibernate event listener that reports every write to an entity the brand product search index is built from, as
 * the product and the index scopes the write changes, to [BrandProductSearchIndexRefreshScheduler].
 *
 * Hibernate only fires these events while it flushes a write, so the listener passes the current read-write session
 * along with each write; an event raised without one fails the write instead of dropping its refresh. The transactor
 * is injected as a provider because it depends on the session factory that builds this listener.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogBrandProductSearchIndexEventListener @Inject constructor(
    private val scheduler: BrandProductSearchIndexRefreshScheduler,
    private val transactorProvider: Provider<Transactor>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val session by lazy(::currentWriteSession)
        when (val dbEntity = event.entity) {
            is DbCatalogProduct -> {
                scheduler.schedule(session, dbEntity.token, setOf(UpdateScope.FULL), PRODUCT_CREATE)
            }
            is DbCatalogProductOption -> {
                scheduler.schedule(
                    session,
                    dbEntity.productToken,
                    setOf(UpdateScope.CORE_DATA, UpdateScope.INVENTORY_UNITS),
                    PRODUCT_UPDATE,
                )
            }
            is DbCatalogProductListingQualityRecommendation -> {
                scheduler.schedule(
                    session,
                    dbEntity.productToken,
                    setOf(UpdateScope.LISTING_QUALITY_RECOMMENDATIONS),
                    PRODUCT_UPDATE,
                )
            }
            is DbCatalogAdminDelistedProduct -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.IS_SEARCHABLE), PRODUCT_UPDATE)
            }
            is DbCatalogInternalProductReview -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.IS_SEARCHABLE), PRODUCT_UPDATE)
            }
            is DbCatalogBrandProductTagRelation -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.PRODUCT_TAGS), PRODUCT_UPDATE)
            }
            is DbCatalogProductListingQualityIssue -> {
                scheduler.schedule(
                    session = session,
                    productToken = dbEntity.productListingQualityMetrics.productToken,
                    changedScopes = setOf(UpdateScope.LISTING_QUALITY_ISSUES),
                    origin = PRODUCT_UPDATE,
                )
            }
            is DbCatalogsProductOptionAvailableInventoryUnit -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.INVENTORY_UNITS), PRODUCT_UPDATE)
            }
            is DbCatalogWebBridgeImportJobItem -> {
                if (dbEntity.productToken != null) {
                    scheduler.schedule(session, dbEntity.productToken!!, setOf(UpdateScope.WEB_BRIDGE), PRODUCT_UPDATE)
                }
            }
            is DbCatalogProductCustomization -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.CORE_DATA), PRODUCT_UPDATE)
            }
            is DbCatalogProductInventorySignals -> {
                scheduler.schedule(
                    session = session,
                    productToken = dbEntity.token,
                    changedScopes = setOf(UpdateScope.INVENTORY_SIGNALS),
                    origin = PRODUCT_UPDATE,
                )
            }
            is DbCatalogProductBasedCollectionItem -> {
                scheduler.schedule(
                    session,
                    dbEntity.productToken,
                    setOf(UpdateScope.PRODUCT_COLLECTIONS),
                    PRODUCT_UPDATE,
                )
            }
            is DbCatalogProductOptionFulfillmentStrategy -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.CORE_DATA), PRODUCT_UPDATE)
            }
            is DbCatalogProductDormantStatus -> {
                if (dbEntity.isDormantEligible) {
                    scheduler.schedule(session, dbEntity.token, setOf(UpdateScope.DORMANT_STATUS), PRODUCT_UPDATE)
                }
            }
            is DbCatalogProductRelativePosition -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.RELATIVE_POSITION), PRODUCT_UPDATE)
            }
            is DbCatalogProductPublishReadiness -> {
                scheduler.schedule(session, dbEntity.token, setOf(UpdateScope.PUBLISH_READINESS), PRODUCT_UPDATE)
            }
            // listen to other relevant events here
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val session by lazy(::currentWriteSession)
        when (val dbEntity = event.entity) {
            is DbCatalogProduct -> {
                scheduler.schedule(session, dbEntity.token, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductOption -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductListingQualityRecommendation -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogAdminDelistedProduct -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogInternalProductReview -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogBrandProductTagRelation -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductListingQualityIssue -> {
                scheduler.schedule(
                    session = session,
                    productToken = dbEntity.productListingQualityMetrics.productToken,
                    changedScopes = getUpdateScopes(dbEntity, event),
                    origin = PRODUCT_UPDATE,
                )
            }
            is DbCatalogsProductOptionAvailableInventoryUnit -> {
                scheduler.schedule(
                    session = session,
                    productToken = dbEntity.productToken,
                    changedScopes = getUpdateScopes(dbEntity, event),
                    origin = PRODUCT_UPDATE,
                )
            }
            is DbCatalogWebBridgeImportJobItem -> {
                if (dbEntity.productToken != null) {
                    scheduler.schedule(
                        session = session,
                        productToken = dbEntity.productToken!!,
                        changedScopes = getUpdateScopes(dbEntity, event),
                        origin = PRODUCT_UPDATE,
                    )
                }
            }
            is DbCatalogProductCustomization -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductInventorySignals -> {
                scheduler.schedule(session, dbEntity.token, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductBasedCollectionItem -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductOptionFulfillmentStrategy -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductDormantStatus -> {
                scheduler.schedule(session, dbEntity.token, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductRelativePosition -> {
                scheduler.schedule(session, dbEntity.productToken, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            is DbCatalogProductPublishReadiness -> {
                scheduler.schedule(session, dbEntity.token, getUpdateScopes(dbEntity, event), PRODUCT_UPDATE)
            }
            // listen to other relevant events here
        }
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val session by lazy(::currentWriteSession)
        when (val dbEntity = event.entity) {
            is DbCatalogProductBasedCollectionItem -> {
                scheduler.schedule(
                    session,
                    dbEntity.productToken,
                    setOf(UpdateScope.PRODUCT_COLLECTIONS),
                    PRODUCT_UPDATE,
                )
            }
            is DbCatalogProductInventorySignals -> {
                scheduler.schedule(
                    session = session,
                    productToken = dbEntity.token,
                    changedScopes = setOf(UpdateScope.INVENTORY_SIGNALS),
                    origin = PRODUCT_UPDATE,
                )
            }
            is DbCatalogProductDormantStatus -> {
                if (dbEntity.isDormantEligible) {
                    scheduler.schedule(session, dbEntity.token, setOf(UpdateScope.DORMANT_STATUS), PRODUCT_UPDATE)
                }
            }
            is DbCatalogProductRelativePosition -> {
                scheduler.schedule(session, dbEntity.productToken, setOf(UpdateScope.RELATIVE_POSITION), PRODUCT_UPDATE)
            }
            is DbCatalogProductPublishReadiness -> {
                scheduler.schedule(session, dbEntity.token, setOf(UpdateScope.PUBLISH_READINESS), PRODUCT_UPDATE)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    private fun currentWriteSession(): WriteSession = checkNotNull(transactorProvider.get().joinReadWrite()) {
        "Brand product search index listener fired outside a read-write transaction"
    }

    private fun getUpdateScopes(dbEntity: Any, event: PostUpdateEvent): Set<UpdateScope> {
        return BrandProductSearchIndexUpdateScopeResolver.resolveChangedScopes(
            entityClass = dbEntity::class,
            changedPropertyNames = event.getChangedPropertyNames(),
        )
    }
}
