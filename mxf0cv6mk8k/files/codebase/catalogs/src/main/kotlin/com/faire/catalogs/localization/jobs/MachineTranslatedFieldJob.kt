package com.faire.catalogs.localization.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

/**
 * Job to update machineTranslatedEnglishName and machineTranslatedEnglishDescription fields for a product.
 */
internal data class MachineTranslatedFieldJob(
    val productToken: Token<PRODUCT>,
) : MqJob
