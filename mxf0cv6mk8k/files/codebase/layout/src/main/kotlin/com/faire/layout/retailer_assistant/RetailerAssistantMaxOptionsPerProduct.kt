package com.faire.layout.retailer_assistant

import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest

private const val DEFAULT_MAX_OPTIONS_PER_PRODUCT = 20

internal val BatchFetchRetailerAssistantProductsAndBrandsRequest.maxOptionsPerProductOrDefault: Int
    get() = maxOptionsPerProduct ?: DEFAULT_MAX_OPTIONS_PER_PRODUCT
