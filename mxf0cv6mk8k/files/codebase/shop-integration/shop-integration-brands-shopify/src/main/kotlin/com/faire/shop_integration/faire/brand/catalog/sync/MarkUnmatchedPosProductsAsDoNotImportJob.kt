package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink

internal data class MarkUnmatchedPosProductsAsDoNotImportJob(
    val posLinkId: Id<DbPosLink>,
    val faireBrandToken: Token<BRAND>,
) : MqJob
