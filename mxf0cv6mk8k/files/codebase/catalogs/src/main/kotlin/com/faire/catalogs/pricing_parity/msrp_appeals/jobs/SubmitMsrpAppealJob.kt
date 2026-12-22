package com.faire.catalogs.pricing_parity.msrp_appeals.jobs

import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob

data class SubmitMsrpAppealJob(
    val appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
    val decision: CatalogMsrpAppealDecision,
    val decidedByUserToken: Token<USER>,
    val adminComment: String?,
    val optionResolutions: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, MsrpAppealProductOptionOutcome>,
) : MqJob
