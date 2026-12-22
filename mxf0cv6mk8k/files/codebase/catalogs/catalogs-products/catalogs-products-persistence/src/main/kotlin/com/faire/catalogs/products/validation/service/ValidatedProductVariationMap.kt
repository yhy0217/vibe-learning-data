package com.faire.catalogs.products.validation.service

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.product.EntryName
import com.faire.proto.data.ProductVariationType

data class ValidatedProductVariationMap(val entries: List<Entry>) {
    data class Entry(val name: EntryName, val type: ProductVariationType, val values: List<Value>) {
        data class Value(val value: String, val imageToken: Token<IMAGE>?)
    }
}
