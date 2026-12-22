package com.faire.catalogs.category.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

internal data class UpdateBrandCategoriesJob(
    val brandToken: Token<BRAND>,
) : MqJob
