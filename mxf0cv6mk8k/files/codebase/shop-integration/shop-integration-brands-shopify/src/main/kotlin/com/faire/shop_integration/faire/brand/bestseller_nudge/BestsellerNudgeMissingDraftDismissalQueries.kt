package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BestsellerNudgeMissingDraftDismissalQueries : EntityQueries<DbBestsellerNudgeMissingDraftDismissal>(
    DbBestsellerNudgeMissingDraftDismissal::class.java,
) {
    fun singleOrNullByBrandAndProductToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
    ): DbBestsellerNudgeMissingDraftDismissal? {
        return session.createYawnCriteria(DbBestsellerNudgeMissingDraftDismissalTable) { dismissals ->
            addEq(dismissals.brandToken, brandToken)
            addEq(dismissals.faireProductToken, faireProductToken)
        }.uniqueResult()
    }
}
