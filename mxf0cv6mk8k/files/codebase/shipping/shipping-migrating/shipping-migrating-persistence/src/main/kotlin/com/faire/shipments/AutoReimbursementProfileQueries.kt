package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object AutoReimbursementProfileQueries {
    fun singleByBrandToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): DbAutoReimbursementProfile? {
        return session.createYawnCriteria(DbAutoReimbursementProfileTable) { profile ->
            addEq(profile.token, brandToken)
        }.uniqueResult()
    }
}
