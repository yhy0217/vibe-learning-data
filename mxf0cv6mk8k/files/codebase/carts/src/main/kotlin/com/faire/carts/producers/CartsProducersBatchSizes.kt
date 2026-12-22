package com.faire.carts.producers

import com.faire.carts.persistence.CrdbConstants

internal object CartsProducersBatchSizes {
    const val CART_ITEMS_BATCH_SIZE = CrdbConstants.IN_CLAUSE_CHUNK_SIZE
}
