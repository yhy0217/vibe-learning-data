package com.faire.shop_integration.link.brand

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.applyIfNotNull
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.DbBrandLink.Companion.ACTIVE_STATES
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLinkTable
import com.faire.syncjobs.configs.SyncConfig
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.money.CurrencyUnit
import java.sql.Timestamp
import java.time.Instant

internal object BrandLinkQueries {

    fun findByToken(
        session: ReadSession,
        token: Token<RETAILER_POS_BRAND_LINK>,
    ): DbBrandLink {
        return findByTokenOrNull(session, token) ?: throw EntityNotFoundException("DbBrandLink: $token")
    }

    fun findByTokenOrNull(
        session: ReadSession,
        token: Token<RETAILER_POS_BRAND_LINK>,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.token, token)
        }.uniqueResult()
    }

    fun findActiveBrandLinkTokenByPosLinkTokenOrNull(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Token<RETAILER_POS_BRAND_LINK>? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.token, posLinkToken)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(brandLinks.token)
        }.uniqueResult()
    }

    fun findActiveBrandTokenByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(faireBrands.token)
        }.uniqueResult()
    }

    fun findActiveBrandTokensByPosLinkIds(
        session: ReadSession,
        posLinkIds: Collection<Id<DbPosLink>>,
    ): Map<Id<DbPosLink>, Set<Token<BRAND>>> {
        if (posLinkIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addIn(posLinks.id, posLinkIds)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(YawnProjections.pair(posLinks.id, faireBrands.token))
        }.list()
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .mapValues { (_, brandTokens) -> brandTokens.toSet() }
    }

    fun findActiveBrandTokenByMerchantId(
        session: ReadSession,
        merchantId: String,
        posSource: PosIntegrationSource,
    ): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(posLinks.merchantId, merchantId)
            addEq(posLinks.posSource, posSource)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(faireBrands.token)
        }.uniqueResult()
    }

    fun findActiveByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandLink? {
        return findByBrandTokenBase(session, brandToken)
            .applyFilter { brandLinks -> addIn(brandLinks.linkState, ACTIVE_STATES) }
            .uniqueResult()
    }

    fun findAllActiveByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbBrandLink> {
        return findByBrandTokenBase(session, brandToken)
            .applyFilter { brandLinks -> addIn(brandLinks.linkState, ACTIVE_STATES) }
            .list()
    }

    fun hasActiveLinkStateByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Boolean {
        return findByBrandTokenBase(session, brandToken)
            .applyFilter { brandLinks -> addIn(brandLinks.linkState, ACTIVE_STATES) }
            .exists()
    }

    fun findBrandTokensWithActiveBrandAndPosLink(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addIn(faireBrands.token, brandTokens)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            addIn(posLinks.linkState, PosLinkState.LINKING, PosLinkState.LINKED)
            project(faireBrands.token)
        }.set()
    }

    fun findAllPosLinkForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbPosLink> {
        val posLinkIds = session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            addEq(faireBrands.token, brandToken)
            project(brandLinks.pos_link.foreignKey)
        }.list()
        if (posLinkIds.isEmpty()) return listOf()
        return session.createYawnCriteria(DbPosLinkTable) { posLinks ->
            addIn(posLinks.id, posLinkIds)
        }.list()
    }

    private fun findByBrandTokenBase(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): EntityYawnQueryBuilder<DbBrandLink, DbBrandLinkTableDefType> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            addEq(faireBrands.token, brandToken)
        }
    }

    private fun DbBrandLinkEntityQueryScope.addActivePosLinkTokenFilter(
        brandLinks: DbBrandLinkTableDefType,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ) {
        val posLinks = join(brandLinks.pos_link)
        addEq(posLinks.token, posLinkToken)
        addIn(brandLinks.linkState, ACTIVE_STATES)
    }

    fun findActiveBrandLinkCount(session: ReadSession): Long {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.linkState, BrandLinkState.LINKED)
            project(YawnProjections.countDistinct(brandLinks.token))
        }.uniqueResult() ?: 0
    }

    fun getEnqueuableBrandTokens(
        session: ReadSession,
        syncConfig: SyncConfig,
        minEnqueueTime: Instant,
        maxResults: Int,
        requireInventorySyncEnabled: Boolean = false,
    ): Set<Token<BRAND>> {
        return getEnqueuableSyncJobTokens(
            session = session,
            syncConfig = syncConfig,
            minEnqueueTime = minEnqueueTime,
            maxResults = maxResults,
            syncJobTokenType = SyncJobTokenType.BRAND,
            requireInventorySyncEnabled = requireInventorySyncEnabled,
        )
    }

    fun getEnqueuableBrandLinkTokens(
        session: ReadSession,
        syncConfig: SyncConfig,
        minEnqueueTime: Instant,
        maxResults: Int,
    ): Set<Token<RETAILER_POS_BRAND_LINK>> {
        return getEnqueuableSyncJobTokens(
            session = session,
            syncConfig = syncConfig,
            minEnqueueTime = minEnqueueTime,
            maxResults = maxResults,
            syncJobTokenType = SyncJobTokenType.BRAND_LINK,
            requireInventorySyncEnabled = false,
        )
    }

    fun getEnqueuableBrandLinkTokensForShopifySalesChannelBrands(
        session: ReadSession,
        syncConfig: SyncConfig,
        minEnqueueTime: Instant,
        maxResults: Int,
    ): Set<Token<RETAILER_POS_BRAND_LINK>> {
        return getEnqueuableSyncJobTokens(
            session = session,
            syncConfig = syncConfig,
            minEnqueueTime = minEnqueueTime,
            maxResults = maxResults,
            syncJobTokenType = SyncJobTokenType.BRAND_LINK,
            requireInventorySyncEnabled = false,
            posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
        )
    }

    private fun <T> getEnqueuableSyncJobTokens(
        session: ReadSession,
        syncConfig: SyncConfig,
        minEnqueueTime: Instant,
        maxResults: Int,
        syncJobTokenType: SyncJobTokenType,
        requireInventorySyncEnabled: Boolean,
        posSource: PosIntegrationSource? = null,
    ): Set<Token<T>> {
        val newTokens = getNewlyEnqueuableSyncJobTokens(
            session = session,
            syncConfig = syncConfig,
            requireInventorySyncEnabled = requireInventorySyncEnabled,
            maxResults = maxResults,
            syncJobTokenType = syncJobTokenType,
            posSource = posSource,
        )

        val maxRemaining = maxResults - newTokens.size
        require(maxRemaining >= 0)

        val oldTokens = if (maxRemaining > 0) {
            findExistingEnqueuableSyncJobTokens(
                session = session,
                syncConfig = syncConfig,
                minEnqueueTime = minEnqueueTime,
                requireInventorySyncEnabled = requireInventorySyncEnabled,
                maxRemaining = maxRemaining,
                syncJobTokenType = syncJobTokenType,
                posSource = posSource,
            )
        } else {
            listOf()
        }

        return (newTokens + oldTokens).mapToSet { it.toToken<T>() }
    }

    fun findActiveBrandTokensCount(
        session: ReadSession,
        requireInventorySyncEnabled: Boolean = false,
    ): Long {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            addEq(brandLinks.linkState, BrandLinkState.LINKED)
            if (requireInventorySyncEnabled) {
                addEq(brandLinks.inventory_sync_enabled, true)
            }
            project(YawnProjections.countDistinct(faireBrands.token))
        }.uniqueResult() ?: 0
    }

    fun findActiveByPosLinkToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            addActivePosLinkTokenFilter(brandLinks, posLinkToken)
        }.uniqueResult()
    }

    fun findActiveBrandTokenByPosLinkToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(posLinks.token, posLinkToken)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(faireBrands.token)
        }.uniqueResult()
    }

    fun findActiveByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addIn(brandLinks.linkState, ACTIVE_STATES)
        }.uniqueResult()
    }

    // posLinkTokens should correspond to one single DbShopifyShopId.shopifyId
    fun findActiveByPosLinkTokens(
        session: ReadSession,
        posLinkTokens: Set<Token<RETAILER_POS_LINK>>,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addIn(posLinks.token, posLinkTokens)
            addIn(brandLinks.linkState, ACTIVE_STATES)
        }.maxResults(1).uniqueResult()
    }

    fun findByPosLinkTokenAndBrandToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        brandToken: Token<BRAND>,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(posLinks.token, posLinkToken)
            addEq(faireBrands.token, brandToken)
        }.uniqueResult()
    }

    fun activeExistsByPosLinkId(session: ReadSession, posLinkId: Id<DbPosLink>): Boolean {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addIn(brandLinks.linkState, ACTIVE_STATES)
        }.exists()
    }

    fun findUnlinkedByPosLinkToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): List<DbBrandLink> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.token, posLinkToken)
            addEq(posLinks.linkState, PosLinkState.UNLINKED)
        }.list()
    }

    fun findLinkedBrandLinkByMerchantId(
        session: ReadSession,
        posType: RetailerPosType,
        posSource: PosIntegrationSource,
        merchantId: String,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.posType, posType)
            addEq(posLinks.posSource, posSource)
            addEq(posLinks.merchantId, merchantId)
            addEq(brandLinks.linkState, BrandLinkState.LINKED)
        }.uniqueResult()
    }

    fun findLinkedBrandLinkForLinkedPosLinkByMerchantId(
        session: ReadSession,
        posType: RetailerPosType,
        posSource: PosIntegrationSource,
        merchantId: String,
    ): DbBrandLink? {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.posType, posType)
            addEq(posLinks.posSource, posSource)
            addEq(posLinks.merchantId, merchantId)
            addEq(posLinks.linkState, PosLinkState.LINKED)
            addEq(brandLinks.linkState, BrandLinkState.LINKED)
        }.uniqueResult()
    }

    fun findFaireShopCurrencyByPosLinkTokenOrNull(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): CurrencyUnit? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(posLinks.token, posLinkToken)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(faireBrands.shopCurrency)
        }.uniqueResult()
    }

    fun activeExistsByPosToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.token, posLinkToken)
            addIn(brandLinks.linkState, ACTIVE_STATES)
        }.exists()
    }

    fun activeExistsByBrandTokenAndPosSource(
        session: ReadSession,
        brandToken: Token<BRAND>,
        posSource: PosIntegrationSource,
    ): Boolean {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(faireBrands.token, brandToken)
            addEq(posLinks.posSource, posSource)
            addIn(brandLinks.linkState, ACTIVE_STATES)
        }.exists()
    }

    fun getPriceSyncInfoById(
        session: ReadSession,
        id: Id<DbBrandLink>,
    ): PriceSyncInfo {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.id, id)
            project(
                BrandLinkQueries_PriceSyncInfoProjection.create(
                    pushPrices = brandLinks.pushPrices,
                    ongoingPriceSyncBehavior = brandLinks.ongoingPriceSyncBehavior,
                    priceConversionSetting = brandLinks.price_conversion_settings,
                ),
            )
        }.uniqueResult() ?: throw notFound(message = "BrandLink with id: $id not found")
    }

    fun getActiveBrandTokenAndPriceConversionSettingsByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): BrandTokenAndPriceConversionSettings? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            project(
                BrandLinkQueries_BrandTokenAndPriceConversionSettingsProjection.create(
                    brandToken = faireBrands.token,
                    dbPriceConversionSetting = brandLinks.price_conversion_settings,
                ),
            )
        }.uniqueResult()
    }

    fun findActiveShopifyBrandLinkPriceConversionSettingsByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<BrandLinkPriceConversionSettings> {
        if (brandTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addIn(faireBrands.token, brandTokens)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            addEq(posLinks.linkState, PosLinkState.LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            project(
                BrandLinkQueries_BrandLinkPriceConversionSettingsProjection.create(
                    brandToken = faireBrands.token,
                    brandLinkToken = brandLinks.token,
                    priceConversionSetting = brandLinks.price_conversion_settings,
                ),
            )
        }.list()
    }

    fun findActiveShopifyBrandLinksByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbBrandLink> {
        if (brandTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addIn(faireBrands.token, brandTokens)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            addEq(posLinks.linkState, PosLinkState.LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
        }.list()
    }

    /**
     * If the returned map doesn't contain a brand token, it means that the brand is not integrated with
     * Shopify Sales Channel app
     */
    fun faireBrandHasOrderSyncEnabledInShopifySalesChannelAppBatch(
        session: ReadSession,
        brandTokens: List<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val posLinks = join(brandLinks.pos_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(brandLinks.linkState, BrandLinkState.LINKED)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            addIn(faireBrands.token, brandTokens)
            project(YawnProjections.pair(faireBrands.token, brandLinks.push_orders))
        }.list().toMap()
    }

    fun singleActiveShopifyPosLinkIdForBrand(session: ReadSession, brandToken: Token<BRAND>): Id<DbPosLink>? {
        return session.createYawnProjectedCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addEq(faireBrands.token, brandToken)
            addIn(brandLinks.linkState, ACTIVE_STATES)
            addEq(posLinks.posType, SHOPIFY)
            project(posLinks.id)
        }.uniqueResult()
    }

    private fun getNewlyEnqueuableSyncJobTokens(
        session: ReadSession,
        syncConfig: SyncConfig,
        requireInventorySyncEnabled: Boolean,
        maxResults: Int,
        syncJobTokenType: SyncJobTokenType,
        posSource: PosIntegrationSource?,
    ): Set<String> {
        val optionalRequireInventorySyncClause = if (requireInventorySyncEnabled) {
            "AND bl.inventory_sync_enabled = true"
        } else {
            ""
        }

        val identifierTokenColumn = when (syncJobTokenType) {
            SyncJobTokenType.BRAND -> "b.token"
            SyncJobTokenType.BRAND_LINK -> "bl.token"
        }

        val posSourceClause = buildPosSourceClause(posSource)

        val newTokenQuery = session.hibernateSession().createNativeQuery(
            """
          SELECT DISTINCT $identifierTokenColumn
            FROM brand_links bl
            JOIN faire_brands b ON b.id = bl.faire_brand_id
            JOIN pos_links pl ON pl.id = bl.pos_link_id
            LEFT JOIN sync_job_runs sjr ON sjr.sync_job_name = :name
                                        AND sjr.identifier_token = $identifierTokenColumn
          WHERE
            bl.link_state = 'LINKED'
            AND pl.link_state = 'LINKED'
            AND sjr.identifier_token IS NULL
            $posSourceClause
            $optionalRequireInventorySyncClause
          LIMIT :maxResults
          ;
            """.trimIndent(),
        )
            .setParameter("name", syncConfig.uniqueIdentifierName)
            .setParameter("maxResults", maxResults)
            .applyIfNotNull(posSource) {
                setParameter("posSource", posSource!!.name)
            }

        return (newTokenQuery.resultList as List<*>).mapToSet { (it as String) }
    }

    private fun findExistingEnqueuableSyncJobTokens(
        session: ReadSession,
        syncConfig: SyncConfig,
        minEnqueueTime: Instant,
        maxRemaining: Int,
        syncJobTokenType: SyncJobTokenType,
        requireInventorySyncEnabled: Boolean,
        posSource: PosIntegrationSource? = null,
    ): List<String> {
        val optionalRequireInventorySyncClause = if (requireInventorySyncEnabled) {
            "AND bl.inventory_sync_enabled = true"
        } else {
            ""
        }
        val posSourceClause = buildPosSourceClause(posSource)

        val identifierTokenColumn = when (syncJobTokenType) {
            SyncJobTokenType.BRAND -> "b.token"
            SyncJobTokenType.BRAND_LINK -> "bl.token"
        }

        val oldTokenQuery = session.hibernateSession().createNativeQuery(
            """
          SELECT sjr.identifier_token, sjr.enqueued_at, sjr.handler_completed_at
            FROM brand_links bl
            JOIN faire_brands b ON b.id = bl.faire_brand_id
            JOIN pos_links pl ON pl.id = bl.pos_link_id
            JOIN sync_job_runs sjr ON sjr.sync_job_name = :name
                                   AND sjr.identifier_token = $identifierTokenColumn
          WHERE
            bl.link_state = 'LINKED'
            AND pl.link_state = 'LINKED'
            AND sjr.enqueued_at < :minEnqueueTime
            AND sjr.handler_completed_at < :minEnqueueTime
            $posSourceClause
            $optionalRequireInventorySyncClause
          ORDER BY sjr.enqueued_at, sjr.handler_completed_at ASC
          LIMIT :maxResults
          ;
            """.trimIndent(),
        )
            .setParameter("name", syncConfig.uniqueIdentifierName)
            .setParameter("minEnqueueTime", Timestamp.from(minEnqueueTime))
            .setParameter("maxResults", maxRemaining)
            .applyIfNotNull(posSource) {
                setParameter("posSource", posSource!!.name)
            }

        return (oldTokenQuery.resultList as List<Array<*>>).map { queryResult -> (queryResult[0] as String) }
    }

    private fun buildPosSourceClause(posSource: PosIntegrationSource?): String {
        return posSource?.let { "AND pl.pos_source = :posSource" } ?: ""
    }

    @YawnProjection
    data class BrandTokenAndPriceConversionSettings(
        val brandToken: Token<BRAND>,
        val dbPriceConversionSetting: DbPriceConversionSetting,
    )

    @YawnProjection
    data class BrandLinkPriceConversionSettings(
        val brandToken: Token<BRAND>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        val priceConversionSetting: DbPriceConversionSetting,
    )

    @YawnProjection
    data class PriceSyncInfo(
        val pushPrices: Boolean,
        val ongoingPriceSyncBehavior: DbBrandLink.OngoingPriceSyncBehavior,
        val priceConversionSetting: DbPriceConversionSetting,
    )
}

private enum class SyncJobTokenType {
    BRAND,
    BRAND_LINK,
}
