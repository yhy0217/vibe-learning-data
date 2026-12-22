package com.faire.catalogs.pricing_parity.email.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.vendor.amazon.dynamodb.typed.SimpleDynamoTableDef
import com.faire.vendor.amazon.dynamodb.typed.TokenPartitionDynamoKeyDef

internal object MsrpEmailSendsTableDef : SimpleDynamoTableDef<Token<BRAND>>() {
    override val tableName = "catalogs.msrp_email_sends"
    override val primaryKey = TokenPartitionDynamoKeyDef<BRAND>("brand_token")
}
