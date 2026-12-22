package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.vendor.amazon.dynamodb.typed.SimpleDynamoTableDef
import com.faire.vendor.amazon.dynamodb.typed.TokenPartitionDynamoKeyDef

internal object PricingDownrankProductsTableDef : SimpleDynamoTableDef<Token<PRODUCT>>() {
    override val tableName = "shared.pricing_downrank_products"
    override val primaryKey = TokenPartitionDynamoKeyDef<PRODUCT>("product_token")
}
