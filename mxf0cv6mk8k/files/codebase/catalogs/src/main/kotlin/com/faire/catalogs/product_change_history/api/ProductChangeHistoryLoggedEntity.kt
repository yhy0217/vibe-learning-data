package com.faire.catalogs.product_change_history.api

import com.faire.proto.data.ProductFieldChange
import jakarta.inject.Qualifier

/**
 * Annotation to mark a DbEntity class whose annotated fields should be logged to the
 * user-facing product change history when they change.
 *
 * Usage:
 * ```
 * @ProductChangeHistoryLoggedEntity
 * class DbCatalogProduct {
 *     @ProductChangeHistoryLoggedEntity.Field(fieldType = ProductFieldChange.FieldType.LIFECYCLE_STATE)
 *     var lifecycleState: String? = null
 *
 *     var internalField: String? = null  // Not logged
 * }
 * ```
 */
@Qualifier
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class ProductChangeHistoryLoggedEntity {
    /**
     * Annotation to mark individual fields within a @ProductChangeHistoryLoggedEntity that
     * should be logged to the user-facing product change history when they change.
     *
     * @param fieldType The type of field being logged, used for proper deserialization and display
     */
    @Target(AnnotationTarget.FIELD)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class Field(val fieldType: ProductFieldChange.FieldType)
}
