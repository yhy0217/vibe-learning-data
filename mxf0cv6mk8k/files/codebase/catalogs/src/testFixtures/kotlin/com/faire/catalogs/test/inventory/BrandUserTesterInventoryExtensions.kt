package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.endpoint.GetOptionInventoriesAction
import com.faire.catalogs.inventory.endpoint.GetOptionInventoriesByTokensAction
import com.faire.catalogs.inventory.endpoint.UpdateOptionInventoriesAction
import com.faire.catalogs.inventory.endpoint.UpdateProductInventoryAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.product.getOptionByName
import com.faire.proto.data.GetOptionInventoriesByTokenRequest
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOptionInventoryQuantities
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.UpdateInventoryRequest
import com.faire.proto.data.UpdateInventoryResponse
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.proto.data.UpdateOptionInventoriesResponse

fun BrandUserTester.getOptionInventories(
    request: GetOptionInventoriesRequest,
): GetOptionInventoriesResponse {
    return action<GetOptionInventoriesAction>().getOptionInventories(request)
}

fun BrandUserTester.getOptionInventories(
    state: GetOptionInventoriesRequest.State? = null,
    query: String? = null,
    optionLifecycleStates: List<Product.LifecycleState> = listOf(),
    effectiveLifecycleState: Product.LifecycleState? = null,
    lowActivityProductsFilter: BooleanFilter? = null,
): GetOptionInventoriesResponse {
    return action<GetOptionInventoriesAction>().getOptionInventories(
        GetOptionInventoriesRequest(
            state = state,
            query = query,
            optionLifecycleStates = optionLifecycleStates,
            effectiveLifecycleState = effectiveLifecycleState,
            lowActivityProductsFilter = lowActivityProductsFilter,
        ),
    )
}

fun BrandUserTester.getOptionInventoriesByTokens(
    vararg productOptionTokens: String,
): Map<String, ProductOptionInventoryQuantities> {
    return action<GetOptionInventoriesByTokensAction>().getOptionInventoriesByTokens(
        request = GetOptionInventoriesByTokenRequest(productOptionTokens.toList()),
    ).inventoriesByProductOptionToken
}

fun BrandUserTester.updateOnHandInventory(product: Product, quantity: Long?): UpdateInventoryResponse {
    val request = UpdateInventoryRequest(
        onHandUpdatesByToken = mapOf(
            product.options.single().token!! to UpdateInventoryRequest.InventoryUpdate(quantity),
        ),
    )
    return action<UpdateProductInventoryAction>().updateProductInventory(product.token!!, request)
}

// Map of product option token to inventory quantities
fun BrandUserTester.updateOnHandInventories(optionTokensToQuantities: Map<String, Long>) {
    val request = UpdateOptionInventoriesRequest(
        onHandUpdatesByToken = optionTokensToQuantities.mapValues { (_, quantity) ->
            UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = quantity)
        },
    )
    action<UpdateOptionInventoriesAction>().updateOptionInventories(request)
}

// Map of product option names to inventory quantities
fun BrandUserTester.updateOnHandInventoryForProduct(product: Product, optionNamesToQuantities: Map<String, Long?>) {
    val onHandUpdatesByToken = optionNamesToQuantities.map { (name, quantity) ->
        product.getOptionByName(name).token!! to UpdateOptionInventoriesRequest.OptionUpdate(newQuantity = quantity)
    }.toMap()
    action<UpdateOptionInventoriesAction>().updateOptionInventories(
        UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = onHandUpdatesByToken,
        ),
    )
}

fun BrandUserTester.updateProductInventory(product: Product, request: UpdateInventoryRequest): UpdateInventoryResponse {
    return action<UpdateProductInventoryAction>().updateProductInventory(product.token!!, request)
}

fun BrandUserTester.updateOptionInventories(
    request: UpdateOptionInventoriesRequest,
): UpdateOptionInventoriesResponse {
    return action<UpdateOptionInventoriesAction>().updateOptionInventories(request)
}
