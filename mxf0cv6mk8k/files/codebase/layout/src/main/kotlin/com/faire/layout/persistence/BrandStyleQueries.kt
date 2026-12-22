package com.faire.layout.persistence

import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityWithTokenQueries

internal object BrandStyleQueries : EntityWithTokenQueries<DbBrandStyle, BRAND>(DbBrandStyle::class.java)
