package com.faire.catalogs.products

import com.faire.catalogs.product_templates.endpoint.CreateProductTemplateAction
import com.faire.catalogs.product_templates.endpoint.DeleteProductTemplateAction
import com.faire.catalogs.product_templates.endpoint.ListProductTemplatesAction
import com.faire.catalogs.product_templates.endpoint.UpdateProductTemplateAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.proto.data.CreateProductTemplateRequest
import com.faire.proto.data.CreateProductTemplateResponse
import com.faire.proto.data.DeleteProductTemplateResponse
import com.faire.proto.data.ListProductTemplatesResponse
import com.faire.proto.data.TemplateField
import com.faire.proto.data.UpdateProductTemplateRequest
import com.faire.proto.data.UpdateProductTemplateResponse

fun BrandUserTester.createProductTemplate(
    productToken: Token<PRODUCT>,
    name: String,
    includedFields: List<TemplateField>,
): CreateProductTemplateResponse {
    return action<CreateProductTemplateAction>().createProductTemplate(
        brandToken = this.getBrandToken(),
        request = CreateProductTemplateRequest(
            productToken = productToken.id,
            name = name,
            includedFields = includedFields,
        ),
    )
}

fun BrandUserTester.updateProductTemplate(
    token: Token<PRODUCT_TEMPLATE>,
    name: String? = null,
    includedFields: List<TemplateField> = listOf(),
): UpdateProductTemplateResponse {
    return action<UpdateProductTemplateAction>().updateProductTemplate(
        brandToken = this.getBrandToken(),
        token = token,
        request = UpdateProductTemplateRequest(
            name = name,
            includedFields = includedFields,
        ),
    )
}

fun BrandUserTester.deleteProductTemplate(token: Token<PRODUCT_TEMPLATE>): DeleteProductTemplateResponse {
    return action<DeleteProductTemplateAction>().deleteProductTemplate(
        brandToken = this.getBrandToken(),
        token = token,
    )
}

fun BrandUserTester.listProductTemplates(): ListProductTemplatesResponse {
    return action<ListProductTemplatesAction>().listProductTemplates(
        brandToken = this.getBrandToken(),
    )
}
