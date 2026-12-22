package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.DbBrandCartResolutionTicket
import com.faire.carts.persistence.DbBrandCartResolutionTicketTable
import com.faire.carts.persistence.DbBrandCartResolutionTicketTableDefType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.syncjobs.jobs.DbSyncJobRun
import com.faire.syncjobs.jobs.DbSyncJobRunTable
import com.faire.syncjobs.jobs.DbSyncJobRunTableDef
import com.faire.syncjobs.tasks.SteadySyncTask
import com.faire.yawn.YawnTableDef
import com.faire.yawn.criteria.builder.DetachedYawnBuilder
import com.faire.yawn.criteria.query.BaseYawnQueryScope
import com.faire.yawn.criteria.query.ExistsYawnQueryScope
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class AutoResolutionTask @Inject constructor(
    private val transactor: Transactor,
) : SteadySyncTask<BRAND_CART, AutoResolutionJob>(AutoResolutionSyncConfig) {
    // We cannot avoid scanning the whole table when trying to count all records in the table.
    @Suppress("DoNotUseWithoutIndexChecking")
    override fun getAllSyncableTokensCount(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                session.createYawnCriteria(DbBrandCartResolutionTicketTable).rowCount()
            }
        }
    }

    // We cannot avoid scanning the whole table when we're not filtering on the table at all.
    @Suppress("DoNotUseWithoutIndexChecking")
    override fun getTokensToSync(
        limit: Int,
        minEnqueueTime: Instant,
    ): Set<Token<BRAND_CART>> {
        return transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                session.createYawnProjectedCriteria(DbBrandCartResolutionTicketTable) { brandCartResolutionTickets ->
                    val anyJobRunForIdentifier = getSyncJobSubQueryRunForBrandCarts(brandCartResolutionTickets)
                    val oldJobRunForIdentifier =
                        getSyncJobSubQueryRunForBrandCarts(brandCartResolutionTickets) { syncJobRuns ->
                            addLt(syncJobRuns.enqueuedAt, minEnqueueTime)
                        }

                    addOr(
                        YawnSubQueryRestrictions.notExists(anyJobRunForIdentifier),
                        YawnSubQueryRestrictions.exists(oldJobRunForIdentifier),
                    )

                    project(brandCartResolutionTickets.brandCartToken)
                }.maxResults(limit).set()
            }
        }
    }

    override fun createJobForToken(token: Token<BRAND_CART>): AutoResolutionJob = AutoResolutionJob(token)
}

private fun BaseYawnQueryScope<DbBrandCartResolutionTicket, *, *>.getSyncJobSubQueryRunForBrandCarts(
    brandCartResolutionTickets: DbBrandCartResolutionTicketTableDefType,
    additionalCriteria: ExistsYawnQueryScope<DbBrandCartResolutionTicket, DbSyncJobRun, *>.(
        syncJobRuns: DbSyncJobRunTableDef<DbBrandCartResolutionTicket>,
    ) -> Unit = {},
): DetachedYawnBuilder<DbBrandCartResolutionTicket, DbSyncJobRun, *> {
    return createSubQuery(DbSyncJobRunTable.forSubQuery()) { syncJobRuns ->
        // The sync job runs table token type is Token<*>, but the brand cart token type is Token<BRAND_CART>
        @Suppress("UNCHECKED_CAST")
        val brandCartTokenColumn = brandCartResolutionTickets.brandCartToken as YawnTableDef<
            DbBrandCartResolutionTicket,
            DbBrandCartResolutionTicket,
            >.ColumnDef<Token<*>>
        addEq(syncJobRuns.identifierToken, brandCartTokenColumn)
        addEq(syncJobRuns.syncJobName, AutoResolutionSyncConfig.uniqueIdentifierName)

        additionalCriteria(syncJobRuns)
    }
}
