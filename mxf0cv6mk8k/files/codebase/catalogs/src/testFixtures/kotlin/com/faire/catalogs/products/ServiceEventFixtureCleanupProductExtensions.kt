package com.faire.catalogs.products

import com.faire.catalogs.categories.deleteCategoryTreeNodesForProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED

/**
 * Deletes a product and as many of its child tables as we can.
 * Feel free to add more cleanup if we've missed something that needs to be soft deleted alongside the product.
 */
fun ServiceEventFixture.deleteProduct(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    userToken: Token<USER>? = null, // Optional if you want the deletion to have been triggered by a specific user.
) {
    val product = updateProduct(productToken) { event ->
        event.copy(lifecycleState = SOFT_DELETED)
    }

    val options = getProductOptionsByProduct(productToken)
    for (option in options) {
        updateProductOption(option.token) { event ->
            event.copy(
                lifecycleState = SOFT_DELETED,
                state = DELETED,
            )
        }
    }

    val customizations = getProductCustomizationsByProduct(productToken)
    for (customization in customizations) {
        updateProductCustomization(customization.token) { event ->
            event.copy(
                active = false,
            )
        }
    }

    deleteCategoryTreeNodesForProduct(productToken)

    triggerProductLifecycleChange(
        brandToken = brandToken,
        productToken = productToken,
        isCustomProduct = product.custom,
        lifecycleState = SOFT_DELETED,
        actionUserContext = ProductLifecycleStateChangeEvent.ActionUserContext(
            productCreatedSourceUserToken = userToken,
            currentSessionData = null,
        ),
    )
}
