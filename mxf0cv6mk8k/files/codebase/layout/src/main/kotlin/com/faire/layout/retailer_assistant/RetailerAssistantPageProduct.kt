package com.faire.layout.retailer_assistant

import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption

/** A candidate with the options the product page shows a retailer, live available units filled in. */
internal data class RetailerAssistantPageProduct(
    val product: LayoutProduct,
    val options: List<ProductOption>,
)
