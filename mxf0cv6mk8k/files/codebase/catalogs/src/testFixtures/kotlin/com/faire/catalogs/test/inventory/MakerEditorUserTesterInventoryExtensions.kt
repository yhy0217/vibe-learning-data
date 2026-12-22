package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.endpoint.UpdateProductInventoryAction
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.proto.data.Product
import com.faire.proto.data.UpdateInventoryRequest
import com.faire.proto.data.UpdateInventoryResponse

fun MakerEditorUserTester.updateProductInventory(
    product: Product,
    request: UpdateInventoryRequest,
): UpdateInventoryResponse {
    return action<UpdateProductInventoryAction>().updateProductInventory(product.token!!, request)
}
