package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Transient

/**
 * Test embeddable class for validating ProductChangeHistoryLogHibernateListener functionality
 * with @Embedded fields.
 */
@Embeddable
internal class DbTestEmbeddedData {
    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var trackedEmbeddedField: String? = null

    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = WHOLESALE_PRICE)
    var anotherTrackedEmbeddedField: String? = null

    @Column
    var untrackedEmbeddedField: String? = null

    /**
     * Field without @Column annotation - should not be tracked even though it has the annotation.
     */
    @Transient
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var annotatedButNotColumnField: String? = null
}
