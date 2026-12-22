package com.faire.catalogs.taxonomy

import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.haveColumnsChanged
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.DbTaxonomyAttributeValue
import com.faire.taxonomy.DbTaxonomyTypeAttributeValue
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val RELEVANT_COLUMN_NAMES = setOf(
    DbTaxonomyAttribute::deleted.name,
    DbTaxonomyAttributeValue::deleted.name,
    DbTaxonomyTypeAttributeValue::deleted.name,
)

@Singleton
internal class DeleteAttributeValueHibernateListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        if (!(
                event.entity is DbTaxonomyAttribute ||
                    event.entity is DbTaxonomyAttributeValue ||
                    event.entity is DbTaxonomyTypeAttributeValue
                )
        ) {
            return
        }

        // all 3 share the same name for the deleted field
        if (!event.haveColumnsChanged(RELEVANT_COLUMN_NAMES)) return

        when (val entity = event.entity) {
            is DbTaxonomyAttribute -> {
                jobPublisherProvider.get().publish(
                    DeleteProductAttributeValueJob(
                        taxonomyTypeToken = null,
                        taxonomyAttributeValueToken = null,
                        taxonomyAttributeToken = entity.token,
                    ),
                )
            }
            is DbTaxonomyAttributeValue -> {
                jobPublisherProvider.get().publish(
                    DeleteProductAttributeValueJob(
                        taxonomyTypeToken = null,
                        taxonomyAttributeValueToken = entity.token,
                        taxonomyAttributeToken = null,
                    ),
                )
            }
            is DbTaxonomyTypeAttributeValue -> {
                jobPublisherProvider.get().publish(
                    DeleteProductAttributeValueJob(
                        taxonomyTypeToken = entity.taxonomyType?.token,
                        taxonomyAttributeValueToken = entity.taxonomyAttributeValue?.token,
                        taxonomyAttributeToken = null,
                    ),
                )
            }
        }
    }
}
