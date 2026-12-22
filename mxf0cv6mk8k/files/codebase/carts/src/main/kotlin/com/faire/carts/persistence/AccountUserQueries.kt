package com.faire.carts.persistence

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.users.AccountUserStatus
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal object AccountUserQueries {
    fun getActiveAccountUserTokensForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Set<Token<ACCOUNT_USER>> {
        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            project(accountUsers.token)
        }.set()
    }

    fun getAccountUserSummariesPaginated(
        session: ReadSession,
        accountUserTokens: Collection<Token<ACCOUNT_USER>>,
        priorityAccountUserTokens: Collection<Token<ACCOUNT_USER>>,
        pageSize: Int,
        pageNumber: Int,
    ): List<AccountUserSummary> {
        requireRequest(pageSize >= 1) { "$pageSize is not a valid page size" }
        requireRequest(pageNumber - 1 >= 0) { "${pageNumber - 1} is not a valid page number" }

        val summaries = session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            val users = join(accountUsers.user)
            addIn(accountUsers.token, accountUserTokens)
            project(
                AccountUserSummaryRowProjection.create(
                    accountUserToken = accountUsers.token,
                    fullName = YawnProjections.coalesce(users.fullName, ""),
                    profileImageToken = nullable(users.profileImage.foreignKey),
                ),
            )
        }.list()

        val page = summaries
            .sortedWith(
                compareBy<AccountUserSummaryRow> { it.accountUserToken !in priorityAccountUserTokens }
                    .thenBy { it.fullName },
            )
            .drop((pageNumber - 1) * pageSize)
            .take(pageSize)

        val profileImageTokens = page.mapNotNull { it.profileImageToken }
        val imagesByToken = if (profileImageTokens.isEmpty()) {
            mapOf()
        } else {
            ImageQueries.findByTokensWithTags(session, profileImageTokens).associateBy { it.token }
        }

        return page.map { row ->
            AccountUserSummary(
                accountUserToken = row.accountUserToken,
                fullName = row.fullName,
                profileImage = row.profileImageToken?.let { imagesByToken[it] },
            )
        }
    }

    fun getUserTokensCorrespondingToAccountUsers(
        session: ReadSession,
        accountUserTokens: Collection<Token<ACCOUNT_USER>>,
    ): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addIn(accountUsers.token, accountUserTokens)
            project(addIsNotNull(accountUsers.userToken))
        }.set()
    }

    fun getActiveUserTokensForRetailerAccountUsers(
        session: ReadSession,
        accountUserTokens: Collection<Token<ACCOUNT_USER>>,
        retailerToken: Token<RETAILER>,
    ): Set<Token<USER>> {
        if (accountUserTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addIn(accountUsers.token, accountUserTokens)
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            project(addIsNotNull(accountUsers.userToken))
        }.set()
    }

    fun getUserTokensBelongingToRetailer(
        session: ReadSession,
        userTokens: Collection<Token<USER>>,
        retailerToken: Token<RETAILER>,
    ): Set<Token<USER>> {
        if (userTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addIn(accountUsers.userToken, userTokens)
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            project(addIsNotNull(accountUsers.userToken))
        }.set()
    }

    fun getBrandUsers(
        session: ReadSession,
        userTokens: Collection<Token<USER>>,
        brandTokens: Collection<Token<BRAND>>,
    ): List<BrandUserRow> {
        if (userTokens.isEmpty() || brandTokens.isEmpty()) return listOf()

        return session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addIn(accountUsers.userToken, userTokens)
            addIn(accountUsers.brandToken, brandTokens)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            project(
                BrandUserRowProjection.create(
                    userToken = addIsNotNull(accountUsers.userToken),
                    brandToken = addIsNotNull(accountUsers.brandToken),
                ),
            )
        }.list()
    }

    fun userBelongsToRetailer(
        session: ReadSession,
        userToken: Token<USER>,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
            addEq(accountUsers.userToken, userToken)
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
        }.exists()
    }
}

@YawnProjection
internal data class BrandUserRow(
    val userToken: Token<USER>,
    val brandToken: Token<BRAND>,
)

@YawnProjection
internal data class AccountUserSummaryRow(
    val accountUserToken: Token<ACCOUNT_USER>,
    val fullName: String,
    val profileImageToken: Token<IMAGE>?,
)

internal data class AccountUserSummary(
    val accountUserToken: Token<ACCOUNT_USER>,
    val fullName: String,
    val profileImage: DbImage?,
)
