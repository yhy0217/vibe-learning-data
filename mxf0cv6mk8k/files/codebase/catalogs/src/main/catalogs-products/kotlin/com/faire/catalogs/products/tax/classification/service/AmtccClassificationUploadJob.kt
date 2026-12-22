package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.products.tax.classification.AmtccClassificationUploadJobHandler
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/**
 * Uploads one batch of product option tax classifications to AMTCC SFTP.
 * [productOptionTokens] are built into CSV rows in [AmtccClassificationUploadJobHandler].
 */
internal data class AmtccClassificationUploadJob(
    val productOptionTokens: List<Token<PRODUCT_OPTION>>,
    val batchId: String,
) : MqJob
