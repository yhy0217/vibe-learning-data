package com.faire.catalogs.product_option_3d_models.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.jobqueue.MqJob

internal data class GenerateProductOption3dModelJob(
    val modelToken: Token<PRODUCT_OPTION_3D_MODEL>,
    val tripoTaskId: String,
    val startedAtMillis: Long,
) : MqJob
