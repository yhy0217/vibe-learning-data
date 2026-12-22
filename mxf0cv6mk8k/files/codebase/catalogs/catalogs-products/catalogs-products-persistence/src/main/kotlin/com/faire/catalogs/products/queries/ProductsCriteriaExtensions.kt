package com.faire.catalogs.products.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductTableDef
import com.faire.persistence.DbEntity
import com.faire.persistence.TypedCriteria
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere

internal fun <T : Any> YawnQueryScopeWithWhere<T, T>.isPublishedAndForSale(
    products: DbCatalogProductTableDef<T>,
) {
    addEq(products.states.lifecycleState, LifecycleState.PUBLISHED)
    addEq(products.states.state, State.FOR_SALE)
}

fun <T : Any> YawnQueryScopeWithWhere<T, T>.isNotDeleted(
    products: DbCatalogProductTableDef<T>,
) {
    addNotEq(products.states.lifecycleState, LifecycleState.SOFT_DELETED)
}

fun <T : DbEntity> TypedCriteria<T>.isPublishedAndForSale(): TypedCriteria<T> {
    addEq("states.lifecycleState", LifecycleState.PUBLISHED)
    addEq("states.state", State.FOR_SALE)
    return this
}

fun <T : DbEntity> TypedCriteria<T>.isNotDeleted(): TypedCriteria<T> {
    addNotEq("states.lifecycleState", LifecycleState.SOFT_DELETED)
    return this
}
