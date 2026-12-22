package com.faire.catalogs.product_change_history.service

import com.faire.catalogs.inventory.api.DbEntityWithInventoryLocationToken
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggingFilter
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.product_change_history.jobs.RecordProductChangeHistoryLogJob
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.product.DbEntityWithProductOptionToken
import com.faire.product.DbEntityWithProductToken
import com.faire.product.ProductCreationSource
import com.faire.proto.data.ProductFieldChange
import com.google.inject.Provider
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.Session
import org.hibernate.SharedSessionContract
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import javax.persistence.Table

private val logger = Logger.getLogger(ProductArea.PRODUCT_CHANGE_HISTORY)

@Singleton
internal class ProductChangeHistoryLogHibernateListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val clock: Clock,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val changeSourceRecorder: ProductChangeHistoryChangeSourceRecorder,
    private val loggingFilters: Set<ProductChangeHistoryLoggingFilter>,
) : PostInsertEventListener, PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    @Trace
    override fun onPostInsert(event: PostInsertEvent) {
        try {
            val entity = event.entity as? DbEntity ?: return

            if (!ProductChangeHistoryFieldMetadataResolver.isProductChangeHistoryLoggedEntity(entity.javaClass)) {
                return
            }

            val insertedLoggedFields = findInsertedLoggedFields(entity, event)
            if (insertedLoggedFields.isNotEmpty() && passesLoggingFilters(entity, event.session)) {
                publishRecordChangeLogJobs(
                    fieldChanges = insertedLoggedFields,
                    entityName = tableName(entity),
                    entityId = entity.id,
                    productToken = (entity as? DbEntityWithProductToken)?.associatedProductToken,
                    productOptionToken = (entity as? DbEntityWithProductOptionToken)?.associatedProductOptionToken,
                    inventoryLocationToken = (entity as? DbEntityWithInventoryLocationToken)
                        ?.associatedInventoryLocationToken,
                    changeSource = changeSourceFor(event.session, entity),
                )
            }
        } catch (e: Exception) {
            logger.error(e, "Error in ProductChangeHistoryLogHibernateListener onPostInsert")
        }
    }

    @Trace
    override fun onPostUpdate(event: PostUpdateEvent) {
        try {
            val entity = event.entity as? DbEntity ?: return

            if (!ProductChangeHistoryFieldMetadataResolver.isProductChangeHistoryLoggedEntity(entity.javaClass)) {
                return
            }

            val changedLoggedFields = findUpdatedLoggedFields(entity, event)
            if (changedLoggedFields.isNotEmpty() && passesLoggingFilters(entity, event.session)) {
                publishRecordChangeLogJobs(
                    fieldChanges = changedLoggedFields,
                    entityName = tableName(entity),
                    entityId = entity.id,
                    productToken = (entity as? DbEntityWithProductToken)?.associatedProductToken,
                    productOptionToken = (entity as? DbEntityWithProductOptionToken)?.associatedProductOptionToken,
                    inventoryLocationToken = (entity as? DbEntityWithInventoryLocationToken)
                        ?.associatedInventoryLocationToken,
                    changeSource = changeSourceFor(event.session, entity),
                )
            }
        } catch (e: Exception) {
            logger.error(e, "Error in ProductChangeHistoryLogHibernateListener onPostUpdate")
        }
    }

    private fun passesLoggingFilters(entity: Any, session: Session): Boolean {
        return loggingFilters.all { it.shouldLog(session, entity) }
    }

    private fun publishRecordChangeLogJobs(
        fieldChanges: List<ChangedField>,
        entityName: String,
        entityId: Id<out DbEntity>,
        productToken: Token<PRODUCT>?,
        productOptionToken: Token<PRODUCT_OPTION>?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource?,
    ) {
        val changedAt = clock.currentTimeMillis()
        val mdcOp = LoggingMdc.operationId()
        val mdcRop = LoggingMdc.rootOperationId()

        for (fieldChange in fieldChanges) {
            jobPublisherProvider.get().publish(
                RecordProductChangeHistoryLogJob(
                    token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
                    entityName = entityName,
                    entityId = entityId,
                    columnName = fieldChange.propertyName,
                    fieldType = fieldChange.fieldType,
                    oldValue = fieldChange.oldValue,
                    newValue = fieldChange.newValue,
                    changedAt = changedAt,
                    changeType = ProductChangeOperationResolver.resolveChangeOperation(fieldChange.oldValue, fieldChange.newValue),
                    changeSource = changeSource?.toProto(),
                    mdcOp = mdcOp,
                    mdcRop = mdcRop,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                ),
            )
        }
    }

    private fun changeSourceFor(session: SharedSessionContract, entity: Any): ProductCreationSource? {
        // Prefer the mutation-time source so delayed flushes do not depend on the ambient context still being active.
        return changeSourceRecorder.changeSourceFor(session = session, entity = entity) ?: productChangeSourceContext.get()
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun findInsertedLoggedFields(entity: DbEntity, event: PostInsertEvent): List<ChangedField> {
        val entityClass = entity.javaClass
        val propertyNames = event.persister.propertyNames
        val newState = event.state

        return propertyNames.asSequence()
            .withIndex()
            .filter { (_, propertyName) ->
                ProductChangeHistoryFieldMetadataResolver.hasProductChangeHistoryLoggedFieldAnnotation(entityClass, propertyName)
            }
            .flatMap { (index, propertyName) ->
                val newValue = newState?.getOrNull(index)

                val metadata = ProductChangeHistoryFieldMetadataResolver.getFieldMetadata(entityClass, propertyName)

                buildList {
                    if (metadata.isDirectlyAnnotated && newValue != null) {
                        add(
                            ChangedField(
                                propertyName = propertyName,
                                fieldType = ProductChangeHistoryFieldMetadataResolver.getFieldType(entityClass, propertyName),
                                oldValue = null,
                                newValue = newValue,
                            ),
                        )
                    }

                    // Add annotated fields within the embedded object with non-null values
                    for (embeddedField in metadata.annotatedEmbeddedFields) {
                        val newNestedValue = newValue?.let { embeddedField.propertyGetter.get(it) }
                        if (newNestedValue != null) {
                            add(
                                ChangedField(
                                    propertyName = embeddedField.nestedPropertyName,
                                    fieldType = embeddedField.fieldType,
                                    oldValue = null,
                                    newValue = newNestedValue,
                                ),
                            )
                        }
                    }
                }
            }
            .toList()
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun findUpdatedLoggedFields(entity: DbEntity, event: PostUpdateEvent): List<ChangedField> {
        val entityClass = entity.javaClass
        val propertyNames = event.persister.propertyNames

        return propertyNames.asSequence()
            .withIndex()
            .filter { (index, propertyName) ->
                ProductChangeHistoryFieldMetadataResolver.hasProductChangeHistoryLoggedFieldAnnotation(entityClass, propertyName)
                    && event.hasPropertyChanged(index)
            }
            .flatMap { (index, propertyName) ->
                val oldValue = event.oldState?.getOrNull(index)
                val newValue = event.state?.getOrNull(index)

                val metadata = ProductChangeHistoryFieldMetadataResolver.getFieldMetadata(entityClass, propertyName)

                buildList {
                    // Add the directly annotated field if applicable
                    if (metadata.isDirectlyAnnotated) {
                        add(
                            ChangedField(
                                propertyName = propertyName,
                                fieldType = ProductChangeHistoryFieldMetadataResolver.getFieldType(entityClass, propertyName),
                                oldValue = oldValue,
                                newValue = newValue,
                            ),
                        )
                    }

                    // Add annotated fields within the embedded object
                    for (embeddedField in metadata.annotatedEmbeddedFields) {
                        val getter = embeddedField.propertyGetter
                        val oldNestedValue = if (oldValue != null) getter.get(oldValue) else null
                        val newNestedValue = if (newValue != null) getter.get(newValue) else null

                        if (oldNestedValue != newNestedValue) {
                            add(
                                ChangedField(
                                    propertyName = embeddedField.nestedPropertyName,
                                    fieldType = embeddedField.fieldType,
                                    oldValue = oldNestedValue,
                                    newValue = newNestedValue,
                                ),
                            )
                        }
                    }
                }
            }
            .toList()
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun tableName(entity: DbEntity): String {
        return entity.javaClass.getAnnotation(Table::class.java).name
    }

    private data class ChangedField(
        val propertyName: String,
        val fieldType: ProductFieldChange.FieldType,
        val oldValue: Any?,
        val newValue: Any?,
    )

    private fun PostUpdateEvent.hasPropertyChanged(index: Int): Boolean {
        val oldValue = this.oldState?.getOrNull(index)
        val newValue = this.state?.getOrNull(index)
        return oldValue != newValue
    }
}
