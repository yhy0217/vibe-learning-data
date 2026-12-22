package com.faire.catalogs.client

import com.faire.api.DataUpdateStrategy
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest.PriceUpdateStrategy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.proto.product.BrandProductUpdate

fun CatalogsServiceClient.createProduct(
    product: BrandProductUpdate,
    source: ProductCreationSource,
): Product {
    return this.createProduct(CreateProductRequest(product, source.toProto())).product!!
        .withoutLegacyStateFields()
}

fun CatalogsServiceClient.updateProduct(
    product: BrandProductUpdate,
    source: ProductCreationSource = ProductCreationSource.adminBulkUpload,
    pricesStrategy: DataUpdateStrategy = DataUpdateStrategy.MERGE,
    taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status? = null,
): Product {
    return this.updateProduct(
        UpdateProductRequest(
            product = product,
            source = source.toProto(),
            pricesUpdateStrategy = PriceUpdateStrategy.valueOf(pricesStrategy.name),
            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
        ),
    ).product!!
}

fun CatalogsServiceClient.unpublishProduct(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    source: ProductCreationSource = ProductCreationSource.adminBulkUpload,
): Product {
    return updateProduct(
        MessageWithUpdateMaskBuilder<BrandProductUpdate>(
            BrandProductUpdate(brandToken = brandToken.id, token = productToken.id),
        )
            .addProperty(BrandProductUpdate::lifecycleState).withValue(Product.LifecycleState.UNPUBLISHED)
            .build().let { (product, mask) -> product.copy(updateMask = mask) },
        source = source,
        pricesStrategy = DataUpdateStrategy.MERGE,
    )
}
