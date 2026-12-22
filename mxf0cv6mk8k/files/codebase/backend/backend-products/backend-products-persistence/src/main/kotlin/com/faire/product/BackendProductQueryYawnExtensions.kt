// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere

fun <T : Any> YawnQueryScopeWithWhere<T, T>.isPublishedAndForSale(
    products: DbBackendProductTableDef<T>,
) {
    addEq(products.states.lifecycleState, LifecycleState.PUBLISHED)
    addEq(products.states.state, State.FOR_SALE)
}

fun <T : Any> YawnQueryScopeWithWhere<T, T>.isNotDeleted(
    products: DbBackendProductTableDef<T>,
) {
    addNotEq(products.states.lifecycleState, LifecycleState.SOFT_DELETED)
}
