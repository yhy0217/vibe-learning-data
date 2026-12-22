package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.filterNotNullValues
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogMetadataKeys.BRAND_LINK_TOKEN
import com.faire.core.logging.LogMetadataKeys.POS_LINK_MERCHANT_ID
import com.faire.core.logging.LogMetadataKeys.POS_LINK_TOKEN
import com.faire.core.logging.LogMetadataKeys.POS_TYPE
import com.faire.core.logging.LogMetadataKeys.SESSION_BRAND_TOKEN
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.PosCredentialsRefreshedListener
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.syncjobs.context.TokenScopingContext
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)
private val scopingContext = ThreadLocal<ScopeContext>()

@Singleton
internal class BrandLinkScoping @Inject internal constructor(
    private val transactor: Transactor,
) : TokenScopingContext<RETAILER_POS_BRAND_LINK>, PosCredentialsRefreshedListener {

    val faireBrandToken: Token<BRAND>
        get() = getContext().brandToken

    val brandLinkId: Id<DbBrandLink>
        get() = getDetails().brandLinkId

    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>
        get() = getDetails().brandLinkToken

    val posLinkToken: Token<RETAILER_POS_LINK>
        get() = getDetails().posLinkToken

    val linkState: BrandLinkState
        get() = getDetails().linkState

    val posLinkId: Id<DbPosLink>
        get() = getDetails().posLinkId

    val posType: RetailerPosType
        get() = getDetails().posType

    val posSource: PosIntegrationSource
        get() = getDetails().posSource

    val posCredentials: PosCredentials?
        get() = getDetails().posCredentials

    fun brandLinkIdOrNull(): Id<DbBrandLink>? {
        return getContext().details?.brandLinkId
    }

    private fun getContext(): ScopeContext {
        return scopingContext.get() ?: throw IllegalStateException("Not in scope")
    }

    private fun getDetails(): Details {
        val context = getContext()
        return context.details
            ?: throw PosLinkNotFoundException("Pos link for faire token = ${context.brandToken}")
    }

    fun <T> inFaireBrandScope(contextToken: Token<BRAND>, useReplica: Boolean, code: () -> T): T {
        checkCanStart()

        val context = if (useReplica) {
            transactor.callReplicaReadOnly { session ->
                getScopeContextForBrand(session, contextToken)
            }
        } else {
            transactor.callPrimaryReadOnly { session ->
                getScopeContextForBrand(session, contextToken)
            }
        }

        return inContext(context, code)
    }

    override fun populateDiagnosticContext(): Map<String, String> {
        return mapOf(
            LogMetadataKeys.BRAND_TOKEN to faireBrandToken.toString(),
            BRAND_LINK_TOKEN to brandLinkToken.toString(),
            POS_LINK_TOKEN to posLinkToken.toString(),
            POS_LINK_MERCHANT_ID to getDetails().posMerchantId,
        ).filterNotNullValues()
    }

    override fun <T> inTokenScopedContext(
        contextToken: Token<RETAILER_POS_BRAND_LINK>,
        useReplica: Boolean,
        code: () -> T,
    ): T {
        checkCanStart()

        val context = if (useReplica) {
            transactor.callReplicaReadOnly { session ->
                getScopeContextForBrandLink(session, contextToken)
            }
        } else {
            transactor.callPrimaryReadOnly { session ->
                getScopeContextForBrandLink(session, contextToken)
            }
        }
        return inContext(context, code)
    }

    override fun isInScope(): Boolean {
        return scopingContext.get() != null
    }

    fun refreshScope() {
        val existingContext = scopingContext.get()
        checkNotNull(existingContext) { "Cannot refresh scope when scope has not started" }

        val context = transactor.callPrimaryReadOnly { session ->
            getScopeContextForBrand(session, existingContext.brandToken)
        }
        scopingContext.set(context)
    }

    /**
     * Swaps the refreshed pair into the current scope when it belongs to the scoped link's shop and app, so later
     * calls in the same job use it instead of each finding it again in the database.
     */
    override fun onCredentialsRefreshed(posCredentials: PosCredentials) {
        val context = scopingContext.get() ?: return
        val details = context.details ?: return
        val scopedCredentials = details.posCredentials ?: return
        if (scopedCredentials.merchantId != posCredentials.merchantId ||
            scopedCredentials.posSource != posCredentials.posSource
        ) {
            return
        }

        scopingContext.set(context.copy(details = details.copy(posCredentials = posCredentials)))
    }

    private fun getScopeContextForBrandLink(
        session: ReadSession,
        contextToken: Token<RETAILER_POS_BRAND_LINK>,
    ): ScopeContext {
        val dbBrandLink = BrandLinkQueries.findByToken(session, contextToken)
        return ScopeContext(dbBrandLink.faire_brand.token, dbBrandLink.toDetails())
    }

    private fun getScopeContextForBrand(
        session: ReadSession,
        contextToken: Token<BRAND>,
    ): ScopeContext {
        val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, contextToken)
        val details = when {
            activeBrandLinks.isEmpty() -> null
            activeBrandLinks.size == 1 -> activeBrandLinks.single().toDetails()
            else -> {
                logger.warn {
                    "Found ${activeBrandLinks.size} active brand_links during scope resolution " +
                        "[brand=$contextToken, tokens=${activeBrandLinks.map { it.token }}]"
                }
                activeBrandLinks.maxBy { it.updatedAt }.toDetails()
            }
        }
        return ScopeContext(contextToken, details)
    }

    private fun <T> inContext(context: ScopeContext, code: () -> T): T {
        return try {
            scopingContext.set(context)
            LoggingMdc.withLoggingContext(
                map = mapOf(
                    SESSION_BRAND_TOKEN to context.brandToken.id,
                    BRAND_LINK_TOKEN to context.details?.brandLinkToken?.toString(),
                    POS_LINK_MERCHANT_ID to context.details?.posMerchantId,
                    POS_LINK_TOKEN to context.details?.posLinkToken?.toString(),
                    POS_TYPE to context.details?.posType?.toString(),
                ).filterNotNullValues(),
                restorePrevious = true,
            ) {
                code()
            }
        } finally {
            scopingContext.remove()
        }
    }

    private fun checkCanStart() {
        check(!isInScope()) { "Cannot start scope when there is another scope started" }
        check(!transactor.inTransaction()) { "Cannot start scope while inside a transaction" }
    }
}

private data class ScopeContext(
    val brandToken: Token<BRAND>,
    val details: Details?,
)

private data class Details(
    val brandLinkId: Id<DbBrandLink>,
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val linkState: BrandLinkState,
    val posLinkId: Id<DbPosLink>,
    val posType: RetailerPosType,
    val posSource: PosIntegrationSource,
    val posMerchantId: String?,
    val posCredentials: PosCredentials?,
)

private fun DbBrandLink.toDetails(): Details {
    return Details(
        brandLinkId = id,
        brandLinkToken = token,
        posLinkToken = pos_link.token,
        linkState = linkState,
        posLinkId = pos_link.id,
        posType = pos_link.posType,
        posSource = pos_link.posSource,
        posMerchantId = pos_link.merchantId,
        posCredentials = pos_link.credentialsOrNull(),
    )
}
