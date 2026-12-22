package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.ExcludeFromEntityDocs
import com.faire.persistence.Id
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Test entity for validating ProductChangeHistoryLogHibernateListener functionality.
 * This entity is used exclusively in integration tests and is not part of the production schema.
 */
@YawnEntity
@Entity(name = "test_product_change_history_entity")
@Table(name = "test_product_change_history_entity")
@ExcludeFromEntityDocs
@ProductChangeHistoryLoggedEntity
internal class DbTestProductChangeHistoryEntity : DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbTestProductChangeHistoryEntity>

    @Version
    @Column
    var version: Long = 0

    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var trackedName: String? = null

    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    var trackedDescription: String? = null

    @Column
    var untrackedField: String? = null

    /**
     * Field without @Column annotation - should not be tracked even though it has the annotation.
     */
    @Transient
    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    var annotatedTransientField: String? = null

    @Embedded
    var embeddedData: DbTestEmbeddedData? = null
}
