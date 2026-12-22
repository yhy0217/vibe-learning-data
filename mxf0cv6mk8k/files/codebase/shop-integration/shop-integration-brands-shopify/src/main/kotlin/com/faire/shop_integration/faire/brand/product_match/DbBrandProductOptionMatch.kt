package com.faire.shop_integration.faire.brand.product_match

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandProductOptionMatch
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@LoggedEntity
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@YawnEntity
@Table(name = "brand_product_option_matches")
internal class DbBrandProductOptionMatch : DbEntity, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandProductOptionMatch>

    @Column
    @Version
    var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_link: DbBrandLink

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "faire_product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var faire_product_option: DbFaireBrandProductOption

    @Column(name = "faire_product_option_id", insertable = true, updatable = false)
    lateinit var faireProductOptionId: Id<DbFaireBrandProductOption>
        protected set

    @Column(name = "faire_product_option_token", nullable = false, insertable = true, updatable = false)
    lateinit var faireProductOptionToken: Token<PRODUCT_OPTION>
        protected set

  /*
    pos_product_option can be null if:
     * the Faire Product Option was never matched
     * the Faire Product Option was marked as not sold on Shopify (IGNORED match status)
    pos_product_option can have a non-null value even if the match status is UNMATCHED
     * once a pos_product_option is deleted, we update the match status, but we keep the original match for tracking
       purposes and to be able to automatically restore the match if the pos_product_option is restored
   */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pos_product_option_id")
    var pos_product_option: DbPosProductOption? = null
        set(value) {
            field = value
            recomputeMatchStatus()
        }

    @Column(name = "pos_product_option_id", insertable = false, updatable = false)
    var posProductOptionId: Id<DbPosProductOption>? = null
        protected set

    /**
     * The catalog import that created this match.
     * Only populated if [match_source] is [BrandMatchSource.AUTOMATIC_BY_IMPORT].
     *
     * Note that this was added in November 2023. It was backfilled but historical data could not be computed with 100%
     * certainty, so data older than November 2023 should not be treated as fact.
     * At the time it was added, the only use case was to show brand's their latest catalog import, so inaccess to
     * historical data was acceptable.
     *
     * If you have a new use case where you need historical data, take caution or consider using
     * [DbBrandProductMatch.import_id] instead.
     */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = true)
    var brandCatalogImport: DbBrandCatalogImport? = null

    @Column
    @Enumerated(EnumType.STRING)
    var match_source: BrandMatchSource? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var match_status: MatchStatus = MatchStatus.UNMATCHED
        protected set(matchStatus) {
            field = matchStatus
            match_status_sort_order = matchStatus.toSortOrder()
        }

    @Column(nullable = false)
    protected var match_status_sort_order: Long = 0

    /**
     * [MatchStatus.IGNORED] can only be manually set/unset so this is only called when a user changes the status
     * TODO (Raf): make this a database column so this field can be fully computed
     */
    fun ignoreMatch() {
        match_status = MatchStatus.IGNORED
    }

    /**
     * [MatchStatus.IGNORED] can only be manually set/unset so this is only called when a user changes the status
     * TODO (Raf): make this a database column so this field can be fully computed
     */
    fun unIgnoreMatch() {
        if (match_status == MatchStatus.IGNORED) {
            match_status = MatchStatus.UNMATCHED
        }
        recomputeMatchStatus()
    }

    /**
     * @return true if the match status was changed
     */
    fun recomputeMatchStatus(): Boolean {
        val deletedFromPos = pos_product_option?.deleted ?: true
        val deletedFromFaire = (
            faire_product_option.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED
                || faire_product_option.product.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED
            )
        val newMatchStatus = when {
            deletedFromFaire && deletedFromPos -> MatchStatus.DELETED
            deletedFromFaire -> MatchStatus.DELETED_FROM_FAIRE
            match_status == MatchStatus.IGNORED -> MatchStatus.IGNORED
            deletedFromPos -> MatchStatus.UNMATCHED
            pos_product_option != null -> MatchStatus.MATCHED
            else -> MatchStatus.UNMATCHED
        }

        if (match_status == MatchStatus.MATCHED && newMatchStatus == MatchStatus.UNMATCHED) {
            logger.filteredInfo(brand_link.pos_link.token) {
                "Unlinking brand match. " +
                    "[match=$id]" +
                    "[productOption=${faire_product_option.token}]" +
                    "[posOptionId=${pos_product_option?.id}]"
            }
        }

        val matchStatusWasChanged = match_status != newMatchStatus

        match_status = newMatchStatus

        return matchStatusWasChanged
    }

    fun isMatched(): Boolean = match_status == MatchStatus.MATCHED

    fun toBrandProductOptionMatch(): BrandProductOptionMatch {
        return BrandProductOptionMatch(
            productToken = faire_product_option.productToken.id,
            product_option_token = faire_product_option.token.id,
            product_name = faire_product_option.product.name,
            product_option_name = faire_product_option.name,
            image_url = faire_product_option.display_image_url ?: faire_product_option.product.display_image_url,
            sku = faire_product_option.sku,
            updatedAt = updatedAt.millis,
            matchSource = match_source,
            matchStatus = match_status,
            lifecycleState = faire_product_option.lifecycle_state2,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            brandLink: DbBrandLink,
            dbFaireBrandProductOption: DbFaireBrandProductOption,
            init: DbBrandProductOptionMatch.() -> Unit = {},
        ): DbBrandProductOptionMatch {
            if (dbFaireBrandProductOption.product.brand_token != brandLink.faire_brand.token) {
                throw unauthorized("Cannot match a product option not owned by brand")
            }

            val dbMatch = DbBrandProductOptionMatch()
                .apply {
                    val now = clock.currentInstant().toDateTime()
                    createdAt = now
                    updatedAt = now
                    brand_link = brandLink
                    faire_product_option = dbFaireBrandProductOption
                    faireProductOptionId = dbFaireBrandProductOption.id
                    faireProductOptionToken = dbFaireBrandProductOption.token
                    init()
                }

            dbMatch.recomputeMatchStatus()

            session.save(dbMatch)
            return dbMatch
        }

        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            dbFaireBrandProductOption: DbFaireBrandProductOption,
            dbPosProductOption: DbPosProductOption,
            matchSourceData: MatchSourceData,
        ): DbBrandProductOptionMatch {
            return create(session, dbBrandLink, dbFaireBrandProductOption) {
                pos_product_option = dbPosProductOption
                match_source = matchSourceData.source

                if (matchSourceData is MatchSourceData.CatalogImport) {
                    brandCatalogImport = matchSourceData.dbBrandCatalogImport
                }
            }
        }

        /**
         * Represents the data associated with different match sources.
         * This sealed class provides type-safe handling of match source metadata.
         */
        sealed class MatchSourceData(val source: BrandMatchSource) {
            /**
             * Used for all match sources that don't require additional metadata.
             * This includes manual matches, SKU-based matches, suggestions, sync-based matches,
             * and entity resolution matches.
             */
            class Simple(source: BrandMatchSource) : MatchSourceData(source)

            /**
             * Used specifically for catalog import matches.
             * Stores a reference to the catalog import that created the match for tracking purposes.
             */
            class CatalogImport(session: ReadSession, val dbBrandCatalogImport: DbBrandCatalogImport) : MatchSourceData(
                BrandMatchSource.AUTOMATIC_BY_IMPORT,
            )
        }
    }
}

/**
 *  0 is the default, so it should always be last
 */
private fun MatchStatus.toSortOrder(): Long {
    return when (this) {
        MatchStatus.UNMATCHED -> 5L
        MatchStatus.MATCHED -> 4L
        MatchStatus.IGNORED -> 3L
        MatchStatus.DELETED_FROM_FAIRE -> 2L
        MatchStatus.DELETED -> 1L
    }
}
