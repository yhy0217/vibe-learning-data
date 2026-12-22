package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.query.YawnRestrictions.gt
import com.faire.yawn.query.YawnRestrictions.isNull
import org.joda.time.DateTime

internal object ProtectedZipCodeQueries :
    EntityWithTokenQueries<DbProtectedZipCode, PROTECTED_ZIP_CODE>(DbProtectedZipCode::class.java) {
    fun findAllBrandsBlockingSalesInZipCode(
        session: ReadSession,
        zipCode: String,
        now: DateTime,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbProtectedZipCodeTable) { protectedZipCode ->
            addEq(protectedZipCode.zipCode, zipCode)
            addOr(
                gt(protectedZipCode.expiresAt, now),
                isNull(protectedZipCode.expiresAt),
            )

            project(protectedZipCode.brandToken)
        }.set()
    }
}
