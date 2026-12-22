package com.faire.carts.persistence

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries

internal object ProductOptionFlattenedQueries :
    EntityWithTokenQueries<DbProductOptionFlattened, PRODUCT_OPTION>(DbProductOptionFlattened::class.java)
