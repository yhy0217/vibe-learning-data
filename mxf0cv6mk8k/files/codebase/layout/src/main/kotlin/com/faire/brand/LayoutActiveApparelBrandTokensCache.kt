package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CaffeineProvider
import com.faire.layout.persistence.DbBrandAudienceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutActiveApparelBrandTokensCache @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : ActiveApparelBrandTokensCache(caffeineProvider) {
    override fun isApparelBrandDirect(session: ReadSession, brandToken: Token<BRAND>): Boolean {
        return session
            .createYawnProjectedCriteria(DbBrandAudienceTable) { row ->
                addEq(row.token, brandToken)
                project(row.isApparel)
            }
            .uniqueResult() == true
    }

    override fun loadApparelBrands(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val activeApparelTokens = transactor.callPrimaryReadOnly { session ->
            session
                .createYawnProjectedCriteria(DbBrandAudienceTable) { row ->
                    val brands = join(row.brand)
                    addIn(row.token, brandTokens)
                    addEq(row.isApparel, true)
                    addEq(brands.active, true)
                    project(row.token)
                }
                .set()
        }
        return brandTokens.associateWith { it in activeApparelTokens }
    }
}
