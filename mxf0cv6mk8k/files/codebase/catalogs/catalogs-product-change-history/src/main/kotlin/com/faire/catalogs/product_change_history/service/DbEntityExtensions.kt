package com.faire.catalogs.product_change_history.service

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.core.reflect.findAnnotation
import com.faire.persistence.DbEntity
import javax.persistence.Table
import kotlin.reflect.KProperty
import kotlin.reflect.jvm.javaField

internal fun Class<out DbEntity>.getTableName(): String {
    return findAnnotation(Table::class.java)!!.name
}

internal fun Class<out DbEntity>.isProductChangeHistoryLoggedEntity(): Boolean {
    return isAnnotationPresent(ProductChangeHistoryLoggedEntity::class.java)
}

internal fun KProperty<*>.hasProductChangeHistoryLoggedEntityFieldAnnotation(): Boolean {
    return javaField?.isAnnotationPresent(ProductChangeHistoryLoggedEntity.Field::class.java) == true
}
