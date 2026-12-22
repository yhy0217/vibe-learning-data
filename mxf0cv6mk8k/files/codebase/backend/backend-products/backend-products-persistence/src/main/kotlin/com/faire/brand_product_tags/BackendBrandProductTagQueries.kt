package com.faire.brand_product_tags

import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.persistence.EntityWithTokenQueries
import com.faire.product.DbBackendBrandProductTag

object BackendBrandProductTagQueries :
    EntityWithTokenQueries<DbBackendBrandProductTag, BRAND_PRODUCT_TAG>(DbBackendBrandProductTag::class.java)
