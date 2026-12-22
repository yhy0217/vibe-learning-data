// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob
import com.faire.proto.product_delisting.DelistedProduct

data class BulkProductDelistingJob(
    val productTokens: Set<Token<PRODUCT>>,
    val brandToken: Token<BRAND>,
    val delistingUserToken: Token<USER>,
    val delistReason: DelistedProduct.Reason,
    val comment: String,
) : MqJob
