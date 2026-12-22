package com.faire.layout_compiler.product_tiles.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Producer provides PreorderableProductUtilsUser.
 */
@Singleton
class PreorderableProductUtilsUserProducer @Inject internal constructor(
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
) : Producer {
    @Produces
    fun produce(): PreorderableProductUtilsUser {
        return preorderableProductUtilsUserProvider.get()
    }
}
