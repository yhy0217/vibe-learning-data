package com.faire.carts.persistence

import com.faire.common.TokenType.BRAND_ACCOUNT
import com.faire.persistence.EntityWithTokenQueries

internal object BrandAccountQueries : EntityWithTokenQueries<DbBrandAccount, BRAND_ACCOUNT>(DbBrandAccount::class.java)
