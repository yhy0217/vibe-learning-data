package com.faire.carts.replication

import com.faire.carts.persistence.DbProductOption
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.product.FetchVariationMapLocalizedDataJob
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsProductOptionEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val clock: Clock,
) : PostInsertEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val dbProductOption = (event.entity as? DbProductOption) ?: return

        val jobPublisher = jobPublisherProvider.get()
        val job = FetchVariationMapLocalizedDataJob(
            dbProductOption.productToken,
            setOf(dbProductOption.token),
            null,
        )

        jobPublisher.delayedPublish(job, publishAt = clock.currentDateTime().plusMinutes(5))
    }
}
