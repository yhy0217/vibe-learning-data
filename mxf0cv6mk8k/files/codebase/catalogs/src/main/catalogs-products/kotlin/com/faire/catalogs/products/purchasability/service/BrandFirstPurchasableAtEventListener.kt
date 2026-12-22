package com.faire.catalogs.products.purchasability.service

import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.purchasability.jobs.BrandProductSetFirstPurchasableAtJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val ACTIVE_NAME = DbCatalogBrand::active.name

@Singleton
internal class BrandFirstPurchasableAtEventListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostInsertEventListener, PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val dbBrand = event.entity as? DbCatalogBrand ?: return

        if (dbBrand.active) {
            enqueueFirstPurchasableAtJob(dbBrand.token)
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbBrand = event.entity as? DbCatalogBrand ?: return
        val propertyNamesWithIndex = event.persister.propertyNames.withIndex()
        val activeIndex = propertyNamesWithIndex.single { nameWithIndex ->
            nameWithIndex.value == ACTIVE_NAME
        }.index

        val oldState = event.oldState[activeIndex]
        val newState = event.state[activeIndex]
        if (oldState != true && newState == true) {
            enqueueFirstPurchasableAtJob(dbBrand.token)
        }
    }

    private fun enqueueFirstPurchasableAtJob(brandToken: Token<BRAND>) {
        jobPublisherProvider.get().publish(
            BrandProductSetFirstPurchasableAtJob(
                brandToken = brandToken,
            ),
        )
    }
}
