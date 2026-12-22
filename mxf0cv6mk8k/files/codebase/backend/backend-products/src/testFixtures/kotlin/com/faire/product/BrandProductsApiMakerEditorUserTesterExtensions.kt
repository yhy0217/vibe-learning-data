package com.faire.product

import com.faire.product.api.BrandProductsApi
import com.faire.proto.data.GetAvailableReducedTaxRatesResponse
import com.faire.users.maker_editor.MakerEditorUserTester

fun MakerEditorUserTester.getAvailableReducedTaxRates(): GetAvailableReducedTaxRatesResponse {
    return api<BrandProductsApi>().getAvailableReducedTaxRates()
}
