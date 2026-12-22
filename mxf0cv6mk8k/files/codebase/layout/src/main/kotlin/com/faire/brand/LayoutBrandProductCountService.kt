package com.faire.brand

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.layout.persistence.DbBrandProductCount
import com.faire.layout.persistence.DbBrandProductCountTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.CountType
import com.faire.product.CountType.SEASON_PREORDERABLE_ALL
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.CategoryTreeType.CONTROL
import com.faire.proto.data.SeasonYear
import com.faire.proto.data.UserGroup
import com.faire.proto.data.UserGroup.ALL_USERS
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandProductCountService @Inject internal constructor(
    private val transactor: Transactor,
    private val categoryTreeService: CategoryTreeService,
) : BrandProductCountService {

    override fun getBrandTokensWithApparelPreorders(
        countType: CountType,
        totalCountGreaterThan: Long,
        excludedBrandTokens: Set<Token<BRAND>>,
        excludeTestBrands: Boolean,
        candidateBrandTokens: Set<Token<BRAND>>?,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            getBrandTokensFromBrandProductCount(
                session = session,
                countType = countType,
                treeType = CONTROL,
                userGroup = ALL_USERS,
                totalCountGreaterThan = totalCountGreaterThan,
                excludedBrandTokens = excludedBrandTokens,
                excludeTestBrands = excludeTestBrands,
                candidateBrandTokens = candidateBrandTokens,
            )
        }
    }

    override fun getBrandProductCountForApparelPreorderSeasonYear(
        brandToken: Token<BRAND>,
        seasonYear: SeasonYear,
    ): Long {
        val identifierPrefix = seasonYear.identifier!!
        val explicitC3PathIdentifiers = categoryTreeService.getApparelTree().generalCategoryPathIdentifiersAtTreeLevel(3)
        return transactor.callReplicaReadOnly { session ->
            getAllBrandCountForApparelPreorderSeasonYear(
                session = session,
                brandToken = brandToken,
                identifierPrefix = identifierPrefix,
            ).asSequence()
                .filter { it.cid.identifier.substringAfter("$identifierPrefix|") in explicitC3PathIdentifiers }
                .sumOf { it.totalCount }
        }
    }

    override fun getSeasonYearCategoryCountByBrandToken(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<BrandSeasonYearCategoryCount>> {
        TODO("Not implemented")
    }

    override fun getBrandCountForSeasonYear(
        treeType: CategoryTreeType,
        userGroup: UserGroup,
        seasonYear: SeasonYear,
        combinePreorderSeasons: Boolean,
    ): Long {
        TODO("Not implemented")
    }

    override fun computeSeasonYearProductCategoryIdentifiers(
        brandTokens: Set<Token<BRAND>>,
        excludeTestBrands: Boolean,
    ): List<String> {
        TODO("Not implemented")
    }

    override fun getBrandsTokensWithMinimumProducts(brandTokens: List<Token<BRAND>>): Set<Token<BRAND>> {
        TODO("Not implemented")
    }

    private fun getBrandTokensFromBrandProductCount(
        session: ReadSession,
        countType: CountType,
        treeType: CategoryTreeType?,
        userGroup: UserGroup?,
        totalCountGreaterThan: Long = 0,
        excludedBrandTokens: Set<Token<BRAND>> = setOf(),
        excludeTestBrands: Boolean = false,
        candidateBrandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandProductCountTable) { row ->
            val brands = join(row.brand)
            addEq(row.cid.countType, countType)
            addGt(row.totalCount, totalCountGreaterThan)
            applyIfNotNull(treeType) { addEq(row.cid.categoryTreeTypeValue, it.value) }
            applyIfNotNull(userGroup) { addEq(row.cid.categoryTreeUserGroupValue, it.value) }
            addNotIn(row.cid.brandToken, excludedBrandTokens)
            applyIfNotNull(candidateBrandTokens) { addIn(row.cid.brandToken, it) }
            addEq(brands.active, true)
            applyIf(excludeTestBrands) {
                addNotLike(brands.name, "Some Test Brand%")
            }
            project(row.cid.brandToken)
        }.distinct().set()
    }

    private fun getAllBrandCountForApparelPreorderSeasonYear(
        session: ReadSession,
        brandToken: Token<BRAND>,
        identifierPrefix: String,
    ): List<DbBrandProductCount> {
        return session.createYawnCriteria(DbBrandProductCountTable) { row ->
            val brands = join(row.brand)
            addEq(row.cid.brandToken, brandToken)
            addEq(brands.active, true)
            addEq(row.cid.countType, SEASON_PREORDERABLE_ALL)
            addEq(row.cid.categoryTreeTypeValue, CONTROL.value)
            addEq(row.cid.categoryTreeUserGroupValue, ALL_USERS.value)
            addLike(row.cid.identifier, "$identifierPrefix|%")
        }.list()
    }
}
