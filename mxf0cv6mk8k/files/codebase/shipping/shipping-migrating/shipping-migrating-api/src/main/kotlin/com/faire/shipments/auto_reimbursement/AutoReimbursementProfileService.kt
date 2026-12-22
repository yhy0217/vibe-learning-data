package com.faire.shipments.auto_reimbursement

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.shipping.AutoReimbursementProfile

interface AutoReimbursementProfileService {
    fun getAutoReimbursementProfile(
        brandToken: Token<BRAND>,
    ): AutoReimbursementProfile

    fun createOrUpdateAutoReimbursementProfile(
        brandToken: Token<BRAND>,
        newState: AutoReimbursementProfile.State,
    ): AutoReimbursementProfile
}
