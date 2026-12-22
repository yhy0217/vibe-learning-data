package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenContextJob

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal data class BrandShopifyCatalogImportLinkBySkuJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    val lastShopifyProductId: String?,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>
