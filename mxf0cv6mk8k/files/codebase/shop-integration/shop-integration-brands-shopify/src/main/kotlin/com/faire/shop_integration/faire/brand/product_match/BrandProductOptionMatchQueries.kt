package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.Product
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.faire.brand.DbFaireBrandProductTable
import com.faire.shop_integration.faire.brand.bestseller_nudge.BestsellerNudgeDismissalActionType
import com.faire.shop_integration.faire.brand.bestseller_nudge.DbBestsellerNudgeMissingDraftDismissalTable
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.DetachedProjectedYawnBuilder
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PaginationResult
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.gt
import com.faire.yawn.query.YawnRestrictions.isNull
import com.faire.yawn.query.YawnRestrictions.or
import org.hibernate.sql.JoinType
import org.joda.time.DateTime

internal object BrandProductOptionMatchQueries : EntityQueries<DbBrandProductOptionMatch>(
    DbBrandProductOptionMatch::class.java,
) {
    private const val POS_OPTION_ID_CHUNK_SIZE = 1000

    private fun criteriaByBrandLinkId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): EntityYawnQueryBuilder<DbBrandProductOptionMatch, DbBrandProductOptionMatchTableDefType> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            addEq(matches.brand_link, brandLinkId)
        }
    }

    fun findByBrandLinkId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbBrandProductOptionMatch> {
        return criteriaByBrandLinkId(session, brandLinkId).list()
    }

    fun singleByFaireOptionToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionToken: Token<PRODUCT_OPTION>,
    ): DbBrandProductOptionMatch {
        return singleOrNullByFaireOptionToken(session, brandLinkId, faireOptionToken)
            ?: throw EntityNotFoundException("DbBrandProductOptionMatch: $brandLinkId $faireOptionToken")
    }

    fun singleOrNullByFaireOptionToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionToken: Token<PRODUCT_OPTION>,
    ): DbBrandProductOptionMatch? {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                addEq(matches.faireProductOptionToken, faireOptionToken)
            }
            .uniqueResult()
    }

    fun findByFaireOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<DbBrandProductOptionMatch> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                addIn(matches.faireProductOptionToken, faireOptionTokens)
            }
            .list()
    }

    fun findMatchedByFaireOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<DbBrandProductOptionMatch> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { match ->
            addEq(match.brand_link, brandLinkId)
            addIn(match.faireProductOptionToken, faireOptionTokens)
            addEq(match.match_status, MATCHED)
        }.list()
    }

    fun findMatchedShopifySalesChannelOptionPricePushRowsByFaireProductTokens(
        session: ReadSession,
        faireProductTokens: Collection<Token<PRODUCT>>,
    ): List<MatchedShopifySalesChannelOptionPricePushRow> {
        if (faireProductTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)
            val brandLinks = join(matches.brand_link)
            val posLinks = join(brandLinks.pos_link)

            addIn(faireProductOptions.productToken, faireProductTokens)
            addEq(matches.match_status, MATCHED)
            addNotEq(faireProductOptions.lifecycle_state2, Product.LifecycleState.SOFT_DELETED)
            addNotEq(faireProducts.lifecycle_state2, Product.LifecycleState.SOFT_DELETED)
            addIn(brandLinks.linkState, DbBrandLink.ACTIVE_STATES)
            addEq(posLinks.linkState, PosLink.PosLinkState.LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)

            project(
                BrandProductOptionMatchQueries_MatchedShopifySalesChannelOptionPricePushRowProjection.create(
                    productToken = faireProductOptions.productToken,
                    optionMatchId = matches.id,
                    faireProductId = faireProductOptions.productId,
                    brandLinkToken = brandLinks.token,
                ),
            )
        }.list()
    }

    fun findMatchedPosOptionIdsByFaireOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<Id<DbPosProductOption>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MATCHED)
            addIn(matches.faireProductOptionToken, faireOptionTokens)

            project(matches.pos_product_option.foreignKey)
        }.list()
    }

    fun findFaireOptionTokensMissingMatches(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Set<Token<PRODUCT_OPTION>> {
        val tokensWithMatches = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            addEq(matches.brand_link, brandLinkId)
            addIn(matches.faireProductOptionToken, faireOptionTokens)
            project(matches.faireProductOptionToken)
        }.list().filterNotNull().toSet()
        return faireOptionTokens.toSet() - tokensWithMatches
    }

    fun findCurrenciesByProductOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<String>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val posProductOptions = join(matches.pos_product_option)
            val prices = join(posProductOptions.prices)

            addEq(matches.brand_link, brandLinkId)
            addIn(matches.faireProductOptionToken, productOptionTokens)
            addEq(matches.match_status, MatchStatus.MATCHED)
            addEq(prices.deleted, false)

            project(
                BrandProductOptionMatchQueries_ProductOptionTokenAndCurrencyProjection.create(
                    productOptionToken = matches.faireProductOptionToken,
                    currency = prices.currency_code,
                ),
            )
        }
            .list()
            .groupBy(
                keySelector = { it.productOptionToken },
                valueTransform = { it.currency },
            )
    }

    fun findByPosOptionIdsAndDeleted(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
        onlyIncludeDeleted: Boolean,
        excludedMatchStatuses: Collection<MatchStatus> = setOf(),
    ): List<DbBrandProductOptionMatch> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            addEq(brandProductOptionMatches.brand_link, brandLinkId)
            addEq(posProductOptions.deleted, onlyIncludeDeleted)
            addIn(posProductOptions.id, posOptionIds)
            if (excludedMatchStatuses.isNotEmpty()) {
                addNotIn(brandProductOptionMatches.match_status, excludedMatchStatuses)
            }
        }.list()
    }

    fun findMatchedProductOptionsWithCurrenciesByProductOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, MatchedPosProductOptionDetails> {
        val results = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val prices = join(posProductOptions.prices, JoinType.LEFT_OUTER_JOIN)

            addEq(brandProductOptionMatches.brand_link, brandLinkId)
            addEq(brandProductOptionMatches.match_status, MatchStatus.MATCHED)
            addIn(brandProductOptionMatches.faireProductOptionToken, productOptionTokens)
            addOr(
                isNull(prices.id),
                eq(prices.deleted, false),
            )

            project(
                BrandProductOptionMatchQueries_MatchedPosProductOptionTokenAndDetailsProjection.create(
                    productOptionToken = brandProductOptionMatches.faireProductOptionToken,
                    posProductExternalId = posProducts.external_id,
                    currency = prices.currency_code,
                ),
            )
        }.list()

        return results
            .groupBy { it.productOptionToken }
            .mapValues { (_, groupedResults) ->
                MatchedPosProductOptionDetails(
                    posProductExternalId = groupedResults.first().posProductExternalId,
                    currencies = groupedResults.mapNotNull { it.currency }.distinct(),
                )
            }
    }

    fun getByPosOptionIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
        matchStatuses: Collection<MatchStatus>? = null,
    ): List<DbBrandProductOptionMatch> {
        // TODO(ziqi): clean up DB to make it unique
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                addIn(matches.pos_product_option, posOptionIds)
                if (matchStatuses != null) {
                    addIn(matches.match_status, matchStatuses)
                }
            }
            .list()
    }

    fun getMatchedFaireBrandProductTokensByPosOptionId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
    ): Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatch ->
            addEq(brandProductOptionMatch.brand_link, brandLinkId)
            addEq(brandProductOptionMatch.match_status, MATCHED)
            addIn(brandProductOptionMatch.pos_product_option, posOptionIds)

            project(
                BrandProductOptionMatchQueries_PosProductOptionIdToProductOptionTokenProjection.create(
                    posProductOptionId = brandProductOptionMatch.pos_product_option.foreignKey,
                    faireProductOptionToken = brandProductOptionMatch.faireProductOptionToken,
                ),
            )
        }
            .list()
            .associate { it.posProductOptionId to it.faireProductOptionToken }
    }

    fun getProductIdsAndOptionMatchIdsByPosOptionIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
    ): Map<Id<DbFaireBrandProduct>, List<Id<DbBrandProductOptionMatch>>> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyProjection { matches ->
                val faireProductOptions = join(matches.faire_product_option)
                val faireProducts = join(faireProductOptions.product)
                val posProductOptions = join(matches.pos_product_option)
                addIn(posProductOptions.id, posOptionIds)
                project(
                    BrandProductOptionMatchQueries_ProductIdAndOptionMatchIdProjection.create(
                        productId = faireProducts.id,
                        optionMatchId = matches.id,
                    ),
                )
            }
            .list()
            .groupBy({ it.productId }) { it.optionMatchId }
    }

    fun getMatchedPosOptionIdsByProductTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
    ): Map<Token<PRODUCT>, List<Id<DbPosProductOption>>> {
        if (posOptionIds.isEmpty()) {
            return mapOf()
        }

        return posOptionIds
            .toSet()
            .chunked(POS_OPTION_ID_CHUNK_SIZE)
            .flatMap { posOptionIdChunk ->
                session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                    val faireProductOptions = join(matches.faire_product_option)
                    val posProductOptions = join(matches.pos_product_option)

                    addEq(matches.brand_link, brandLinkId)
                    addEq(matches.match_status, MATCHED)
                    addIn(posProductOptions.id, posOptionIdChunk)

                    project(
                        BrandProductOptionMatchQueries_ProductTokenAndPosProductOptionIdProjection.create(
                            productToken = faireProductOptions.productToken,
                            posProductOptionId = posProductOptions.id,
                        ),
                    )
                }.list()
            }
            .groupBy({ it.productToken }) { it.posProductOptionId }
    }

    fun getDistinctProductIdsByPosLinkTokenAndPosProductId(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val brandLinks = join(matches.brand_link)
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val posLinks = join(posProductOptions.pos_link)

            addIn(brandLinks.linkState, DbBrandLink.ACTIVE_STATES)
            addEq(matches.match_status, MatchStatus.MATCHED)
            addEq(posProducts.id, posProductId)
            addEq(posLinks.token, posLinkToken)
            addEq(posProductOptions.deleted, false)

            project(faireProductOptions.productToken)
        }.set()
    }

    fun getLinkedProductIdsDetachedCriteria(
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
    ): DetachedProjectedYawnBuilder<
        DbBrandProductOptionMatch,
        DbBrandProductOptionMatch,
        DbBrandProductOptionMatchTableDefType,
        Id<DbPosProduct>,
        > {
        return Yawn.createProjectedDetachedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatch ->
            val posProductOptions = join(brandProductOptionMatch.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(posProducts.pos_link_id, posLinkId)
            addEq(brandProductOptionMatch.brand_link, brandLinkId)
            addEq(brandProductOptionMatch.match_status, MATCHED)
            project(posProducts.id)
        }.distinct()
    }

    fun getMatchedFaireBrandProductTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val faireProductOptions = join(brandProductOptionMatches.faire_product_option)

            addEq(brandProductOptionMatches.match_status, MatchStatus.MATCHED)
            addEq(brandProductOptionMatches.brand_link, brandLinkId)
            addEq(posProducts.id, posProductId)
            addEq(posProductOptions.deleted, false)

            project(faireProductOptions.productToken)
        }.set()
    }

    fun getMatchedPosProductIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireBrandProductToken: Token<PRODUCT>,
    ): Set<Id<DbPosProduct>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { match ->
            val faireProductOption = join(match.faire_product_option)
            val posProductOption = join(match.pos_product_option)
            val posProduct = join(posProductOption.product)

            addEq(match.brand_link, brandLinkId)
            addEq(match.match_status, MATCHED)
            addEq(faireProductOption.productToken, faireBrandProductToken)

            project(posProduct.id)
        }.distinct().set()
    }

    fun getMatchedPosProductIdsForFaireProductToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: Token<PRODUCT>,
    ): Set<Id<DbPosProduct>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { match ->
            val faireProductOptions = join(match.faire_product_option)
            val posProductOptions = join(match.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(match.brand_link, brandLinkId)
            addEq(match.match_status, MATCHED)
            addEq(faireProductOptions.productToken, faireProductToken)
            addEq(posProductOptions.deleted, false)
            addEq(posProducts.deleted, false)

            project(posProducts.id)
        }.distinct().set()
    }

    fun findFaireProductTokensWithLivePosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductTokens: Collection<Token<PRODUCT>>,
        deletedPosOptionIds: Collection<Id<DbPosProductOption>>,
    ): Set<Token<PRODUCT>> {
        if (faireProductTokens.isEmpty()) {
            return setOf()
        }

        return faireProductTokens.distinct().chunked(POS_OPTION_ID_CHUNK_SIZE).flatMapTo(mutableSetOf()) { tokenChunk ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val faireProductOptions = join(matches.faire_product_option)
                val posProductOptions = join(matches.pos_product_option)
                val posProducts = join(posProductOptions.product)
                val siblingPosOptions = join(posProducts.options)

                addEq(matches.brand_link, brandLinkId)
                addIn(faireProductOptions.productToken, tokenChunk)
                addEq(posProducts.deleted, false)
                addEq(siblingPosOptions.deleted, false)
                if (deletedPosOptionIds.isNotEmpty()) {
                    for (deletedChunk in deletedPosOptionIds.distinct().chunked(POS_OPTION_ID_CHUNK_SIZE)) {
                        addNotIn(siblingPosOptions.id, deletedChunk)
                    }
                }

                project(faireProductOptions.productToken)
            }.distinct().set()
        }
    }

    fun findLivePosProductIdsForFaireProductToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: Token<PRODUCT>,
    ): Set<Id<DbPosProduct>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val siblingPosOptions = join(posProducts.options)

            addEq(matches.brand_link, brandLinkId)
            addEq(faireProductOptions.productToken, faireProductToken)
            addEq(posProducts.deleted, false)
            addEq(siblingPosOptions.deleted, false)

            project(posProducts.id)
        }.distinct().set()
    }

    fun findDistinctPosProductExternalIdsByPosLinkTokenAndProductToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        brandProductToken: Token<PRODUCT>,
        matchStatuses: List<MatchStatus> = listOf(MatchStatus.MATCHED),
    ): Set<String> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val posLinks = join(posProductOptions.pos_link)

            if (matchStatuses.isNotEmpty()) {
                addIn(matches.match_status, matchStatuses)
            }
            addEq(posLinks.token, posLinkToken)
            addEq(faireProductOptions.productToken, brandProductToken)

            project(posProducts.external_id)
        }.set()
    }

    fun findExternalIdsByPosOptionExternalIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionExternalIds: Collection<String>,
    ): Set<String> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyProjection { matches ->
                val posProductOptions = join(matches.pos_product_option)
                addIn(posProductOptions.external_id, posOptionExternalIds)
                project(posProductOptions.external_id)
            }
            .set()
    }

    fun findAllMatchedByPosOptionExternalId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionExternalIds: Collection<String>,
    ): List<DbBrandProductOptionMatch> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                val posProductOptions = join(matches.pos_product_option)
                addEq(matches.match_status, MatchStatus.MATCHED)
                addIn(posProductOptions.external_id, posOptionExternalIds)
            }
            .list()
    }

    fun findMatchedFaireProductTokensByPosOptionExternalId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionExternalIds: Collection<String>,
    ): Map<String, List<Token<PRODUCT>>> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyProjection { matches ->
                val posProductOptions = join(matches.pos_product_option)
                val faireProductOptions = join(matches.faire_product_option)
                addEq(matches.match_status, MatchStatus.MATCHED)
                addIn(posProductOptions.external_id, posOptionExternalIds)
                project(
                    BrandProductOptionMatchQueries_PosProductOptionExternalIdAndFaireProductTokenProjection.create(
                        posProductOptionExternalId = posProductOptions.external_id,
                        faireProductToken = faireProductOptions.productToken,
                    ),
                )
            }
            .distinct()
            .list()
            .groupBy({ it.posProductOptionExternalId }, { it.faireProductToken })
    }

    /**
     * Returns a list of [PosProductOptionExternalIdAndPosProductId]. It can contain duplicates because it is possible to
     * match a pos product option to two different Faire product option.
     */
    fun findMatchedPosProductOptionIdAndPosProductId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): List<PosProductOptionExternalIdAndPosProductId> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyProjection { matches ->
                addEq(matches.match_status, MatchStatus.MATCHED)
                val posProductOptions = join(matches.pos_product_option)
                val posProducts = join(posProductOptions.product)
                project(
                    BrandProductOptionMatchQueries_PosProductOptionExternalIdAndPosProductIdProjection.create(
                        posProductOptionExternalId = posProductOptions.external_id,
                        posProductId = posProducts.id,
                    ),
                )
            }
            .list()
    }

    fun findIdsByMatchStatus(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        matchStatus: MatchStatus,
    ): List<Id<DbBrandProductOptionMatch>> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyProjection { matches ->
                addEq(matches.match_status, matchStatus)
                project(matches.id)
            }
            .list()
    }

    fun findInMatchStatuses(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        matchStatuses: Collection<MatchStatus>,
    ): List<DbBrandProductOptionMatch> {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                addIn(matches.match_status, matchStatuses)
            }
            .list()
    }

    fun listProductOptionsMissingMatches(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbFaireBrandProductOption> {
        val matchedTokensSubQuery =
            Yawn.createProjectedDetachedCriteria(DbBrandProductOptionMatchTable) { matches ->
                addEq(matches.brand_link, brandLinkId)
                project(matches.faireProductOptionToken)
            }
        return session.createYawnCriteria(DbFaireBrandProductOptionTable) { options ->
            val products = join(options.product)
            addEq(products.brand_token, brandToken)
            addNotIn(options.token, matchedTokensSubQuery)
        }.list()
    }

    fun findPosOptionIdsWithNonDeletedMatches(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOptionIds: Collection<Id<DbPosProductOption>>,
    ): Set<Id<DbPosProductOption>> {
        return posOptionIds
            .chunked(POS_OPTION_ID_CHUNK_SIZE)
            .flatMap { posOptionIdChunk ->
                criteriaByBrandLinkId(session, brandLinkId)
                    .applyProjection { matches ->
                        addIn(matches.pos_product_option, posOptionIdChunk)
                        addNotIn(matches.match_status, MatchStatus.DELETED, MatchStatus.DELETED_FROM_FAIRE)
                        project(matches.pos_product_option.foreignKey)
                    }
                    .list()
            }
            .toSet()
    }

    fun getDeletedFaireProductCountFromOptionMatches(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
    ): Long {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)

            addEq(posProducts.id, posProductId)
            addEq(faireProducts.lifecycle_state2, Product.LifecycleState.SOFT_DELETED)

            project(YawnProjections.countDistinct(faireProducts.token))
        }.uniqueResult() ?: 0L
    }

    fun findOrphanedDraftFaireProductTokens(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
    ): Set<Token<PRODUCT>> {
        val candidateProductTokens = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)

            addEq(posProducts.id, posProductId)
            addEq(posProductOptions.deleted, true)
            addEq(matches.match_status, MatchStatus.UNMATCHED)
            addEq(faireProducts.lifecycle_state2, Product.LifecycleState.DRAFT)

            project(faireProductOptions.productToken)
        }.distinct().set()
        if (candidateProductTokens.isEmpty()) {
            return setOf()
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option, JoinType.LEFT_OUTER_JOIN)

            addIn(faireProductOptions.productToken, candidateProductTokens)

            project(
                BrandProductOptionMatchQueries_FaireProductMatchStateProjection.create(
                    faireProductToken = faireProductOptions.productToken,
                    matchStatus = matches.match_status,
                    posProductOptionDeleted = posProductOptions.deleted,
                ),
            )
        }.list()
            .groupBy { it.faireProductToken }
            .filterValues { productMatches ->
                productMatches.all { it.matchStatus == MatchStatus.UNMATCHED && it.posProductOptionDeleted == true }
            }
            .keys
    }

    fun getMatchForPosProductOption(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
    ): DbBrandProductOptionMatch? {
        return criteriaByBrandLinkId(session, brandLinkId)
            .applyFilter { matches ->
                addEq(matches.pos_product_option, posProductOptionId)
            }
            .uniqueResult()
    }

    fun getByFaireOptionTokensAndMatchedStatuses(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: Set<Token<PRODUCT_OPTION>>,
        matchStatuses: Collection<MatchStatus>,
    ): List<DbBrandProductOptionMatch> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            addEq(matches.brand_link, brandLinkId)
            addIn(matches.faireProductOptionToken, faireOptionTokens)
            addIn(matches.match_status, matchStatuses)
        }.list()
    }

    fun findProductTokensByBrandCatalogImportId(
        session: ReadSession,
        importId: Id<DbBrandCatalogImport>,
        page: Page,
    ): PaginationResult<Token<PRODUCT>> {
        val productTokensFromCatalogImportSubQuery =
            Yawn.createProjectedDetachedCriteria(DbFaireBrandProductTable) { faireProducts ->
                val faireProductOptions = join(faireProducts.options)
                val brandProductOptionMatches = join(faireProductOptions.matches)
                val catalogImports = join(brandProductOptionMatches.brandCatalogImport)

                addEq(catalogImports.id, importId)
                addEq(brandProductOptionMatches.match_source, BrandMatchSource.AUTOMATIC_BY_IMPORT)

                project(faireProducts.token)
            }.distinct()

        return session.createYawnCriteria(DbFaireBrandProductTable) { faireProducts ->
            addIn(faireProducts.token, productTokensFromCatalogImportSubQuery)
        }.listPaginatedWithTotalResults(
            page = page,
            orders = listOf { YawnQueryOrder.asc(createdAt) },
            uniqueColumn = { token },
        ).map { it.token }
    }

    fun countActiveShopifyMatchedProductOptionsMissingAttributesByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productAttributesToCheck: List<ProductAttribute>,
    ): Long {
        val numOfProductOptions = session.createYawnCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val faireBrandProductOptions = join(brandProductOptionMatches.faire_product_option)
            val faireBrandProducts = join(faireBrandProductOptions.product)

            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            val posProducts = join(posProductOptions.product)
            val posProductOptionExtension =
                if (productAttributesToCheck.contains(ProductAttribute.COUNTRY_OF_ORIGIN)) join(posProductOptions._extension) else null

            val brandLinks = join(brandProductOptionMatches.brand_link)
            val posLinks = join(brandLinks.pos_link)

            addEq(brandProductOptionMatches.match_status, MATCHED)
            addEq(faireBrandProducts.brand_token, brandToken)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            addEq(brandLinks.linkState, DbBrandLink.BrandLinkState.LINKED)
            addEq(posLinks.linkState, PosLink.PosLinkState.LINKED)

            addEq(faireBrandProducts.lifecycle_state2, Product.LifecycleState.PUBLISHED)
            addEq(faireBrandProductOptions.lifecycle_state2, Product.LifecycleState.PUBLISHED)
            addEq(posProducts.deleted, false)
            addEq(posProductOptions.deleted, false)

            // Add conditions based on which attributes we want to check — OR-ed so that a product option
            // missing any one of the specified attributes is counted.
            val attributeConditions = buildList {
                if (productAttributesToCheck.contains(ProductAttribute.GTIN)) {
                    add(
                        or(
                            isNull(posProductOptions.upc),
                            eq(posProductOptions.upc, ""),
                        ),
                    )
                }
                if (productAttributesToCheck.contains(ProductAttribute.WEIGHT)) {
                    add(
                        or(
                            isNull(posProductOptions.mass_internal),
                            eq(posProductOptions.mass_internal, 0L),
                        ),
                    )
                }
                if (productAttributesToCheck.contains(ProductAttribute.COUNTRY_OF_ORIGIN) && posProductOptionExtension != null) {
                    add(isNull(posProductOptionExtension.countryOfOrigin))
                }
            }
            if (attributeConditions.isNotEmpty()) {
                addOr(attributeConditions)
            }
        }.rowCount()

        return numOfProductOptions
    }

    fun findMatchedDraftProductOptionRowsForMissingDraftsNudge(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
        keepDismissalCutoff: DateTime,
        maxResults: Int,
    ): List<MissingDraftProductOptionRow> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MATCHED)
            addOr(
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.DRAFT),
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.UNPUBLISHED),
                eq(faireProducts.lifecycle_state2, Product.LifecycleState.DRAFT),
            )
            addEq(posProductOptions.deleted, false)
            addEq(posProducts.deleted, false)
            addNotIn(faireProducts.token, dismissedProductTokensSubQuery(brandToken, keepDismissalCutoff))

            project(
                BrandProductOptionMatchQueries_MissingDraftProductOptionRowProjection.create(
                    faireProductToken = faireProducts.token,
                    faireProductId = faireProducts.id,
                    name = faireProducts.name,
                    imageUrl = faireProducts.display_image_url,
                    posProductExternalId = posProducts.external_id,
                    faireProductOptionToken = faireProductOptions.token,
                    faireProductLifecycleState = faireProducts.lifecycle_state2,
                    faireProductOptionLifecycleState = faireProductOptions.lifecycle_state2,
                ),
            )
        }.maxResults(maxResults).list()
    }

    /**
     * Counts the distinct MATCHED + DRAFT products (excluding dismissed) for the missing-drafts nudge. Unlike
     * [findMatchedDraftProductOptionRowsForMissingDraftsNudge], this is an uncapped aggregate so the summary endpoint
     * reports accurate totals for brands with large catalogs.
     */
    fun countMatchedDraftProductsForMissingDraftsNudge(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
        keepDismissalCutoff: DateTime,
        posProductExternalIds: Collection<String>? = null,
    ): Long {
        if (posProductExternalIds != null && posProductExternalIds.isEmpty()) {
            return 0L
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MATCHED)
            addOr(
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.DRAFT),
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.UNPUBLISHED),
                eq(faireProducts.lifecycle_state2, Product.LifecycleState.DRAFT),
            )
            addEq(posProductOptions.deleted, false)
            addEq(posProducts.deleted, false)
            addNotIn(faireProducts.token, dismissedProductTokensSubQuery(brandToken, keepDismissalCutoff))
            if (posProductExternalIds != null) {
                addIn(posProducts.external_id, posProductExternalIds)
            }

            project(YawnProjections.countDistinct(faireProducts.token))
        }.uniqueResult() ?: 0L
    }

    /**
     * Returns image rows for MATCHED + DRAFT products (excluding dismissed) whose matched POS product external id is in
     * [posProductExternalIds]. Used by the summary endpoint to resolve top-ranked product thumbnails without loading the
     * full draft catalog into memory.
     */
    fun findMatchedDraftProductImagesByPosExternalIds(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
        keepDismissalCutoff: DateTime,
        posProductExternalIds: Collection<String>,
    ): List<MissingDraftProductImageRow> {
        if (posProductExternalIds.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MATCHED)
            addOr(
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.DRAFT),
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.UNPUBLISHED),
                eq(faireProducts.lifecycle_state2, Product.LifecycleState.DRAFT),
            )
            addEq(posProductOptions.deleted, false)
            addEq(posProducts.deleted, false)
            addIn(posProducts.external_id, posProductExternalIds)
            addNotIn(faireProducts.token, dismissedProductTokensSubQuery(brandToken, keepDismissalCutoff))

            project(
                BrandProductOptionMatchQueries_MissingDraftProductImageRowProjection.create(
                    posProductExternalId = posProducts.external_id,
                    faireProductToken = faireProducts.token,
                    imageUrl = faireProducts.display_image_url,
                ),
            )
        }.list()
    }

    fun isMatchedDraftProductForMissingDraftsNudge(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val faireProducts = join(faireProductOptions.product)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MATCHED)
            addOr(
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.DRAFT),
                eq(faireProductOptions.lifecycle_state2, Product.LifecycleState.UNPUBLISHED),
                eq(faireProducts.lifecycle_state2, Product.LifecycleState.DRAFT),
            )
            addEq(posProductOptions.deleted, false)
            addEq(posProducts.deleted, false)
            addEq(faireProducts.token, faireProductToken)
        }.exists()
    }

    private fun dismissedProductTokensSubQuery(
        brandToken: Token<BRAND>,
        keepDismissalCutoff: DateTime,
    ) = Yawn.createProjectedDetachedCriteria(DbBestsellerNudgeMissingDraftDismissalTable) { dismissals ->
        addEq(dismissals.brandToken, brandToken)
        addOr(
            eq(dismissals.actionType, BestsellerNudgeDismissalActionType.DELETE),
            and(
                eq(dismissals.actionType, BestsellerNudgeDismissalActionType.KEEP),
                or(
                    gt(dismissals.lastDismissedAt, keepDismissalCutoff),
                    and(
                        isNull(dismissals.lastDismissedAt),
                        gt(dismissals.createdAt, keepDismissalCutoff),
                    ),
                ),
            ),
        )
        project(dismissals.faireProductToken)
    }

    @YawnProjection
    data class MissingDraftProductOptionRow(
        val faireProductToken: Token<PRODUCT>,
        val faireProductId: Id<DbFaireBrandProduct>,
        val name: String,
        val imageUrl: String?,
        val posProductExternalId: String,
        val faireProductOptionToken: Token<PRODUCT_OPTION>,
        val faireProductLifecycleState: Product.LifecycleState,
        val faireProductOptionLifecycleState: Product.LifecycleState,
    )

    @YawnProjection
    data class MissingDraftProductImageRow(
        val posProductExternalId: String,
        val faireProductToken: Token<PRODUCT>,
        val imageUrl: String?,
    )

    @YawnProjection
    internal data class ProductOptionTokenAndCurrency(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val currency: String,
    )

    @YawnProjection
    data class MatchedShopifySalesChannelOptionPricePushRow(
        val productToken: Token<PRODUCT>,
        val optionMatchId: Id<DbBrandProductOptionMatch>,
        val faireProductId: Id<DbFaireBrandProduct>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )

    @YawnProjection
    internal data class FaireProductMatchState(
        val faireProductToken: Token<PRODUCT>,
        val matchStatus: MatchStatus,
        val posProductOptionDeleted: Boolean?,
    )

    @YawnProjection
    internal data class ProductIdAndOptionMatchId(
        val productId: Id<DbFaireBrandProduct>,
        val optionMatchId: Id<DbBrandProductOptionMatch>,
    )

    @YawnProjection
    data class PosProductOptionExternalIdAndPosProductId(
        val posProductOptionExternalId: String,
        val posProductId: Id<DbPosProduct>,
    )

    @YawnProjection
    internal data class MatchedPosProductOptionTokenAndDetails(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val posProductExternalId: String,
        val currency: String?,
    )

    @YawnProjection
    data class PosProductOptionExternalIdAndFaireProductToken(
        val posProductOptionExternalId: String,
        val faireProductToken: Token<PRODUCT>,
    )

    @YawnProjection
    data class PosProductOptionIdToProductOptionToken(
        val posProductOptionId: Id<DbPosProductOption>,
        val faireProductOptionToken: Token<PRODUCT_OPTION>,
    )

    @YawnProjection
    internal data class ProductTokenAndPosProductOptionId(
        val productToken: Token<PRODUCT>,
        val posProductOptionId: Id<DbPosProductOption>,
    )

    data class MatchedPosProductOptionDetails(
        val posProductExternalId: String,
        val currencies: List<String>,
    )
}
