package com.faire.catalogs.product_attribute_coverage

import com.faire.proto.data.FaireIcon
import com.faire.proto.product.ProductAttributeCoveragePhase

class ProductAttributeCoverageSummary(
    var phase: ProductAttributeCoveragePhase,

    var numOfActiveProductOptionsMissingKeyAttributes: Long? = null,
    var numOfActiveShopifyProductOptionsMissingKeyAttribute: Long? = null,

    var bannerBodyText: String? = null,
    var bannerCta: String? = null,
    var faireBulkProductEditLink: String? = null,
    var bannerIcon: FaireIcon? = null,

    var shopifyModalTitle: String? = null,
    var shopifyModalBodyText: String? = null,
    var shopifyModalCta: String? = null,
    var shopifyBulkProductEditLink: String? = null,
    var shopifyModalCancel: String? = null,

    var isContentSyncEnabled: Boolean? = null,
)
