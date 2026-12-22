package com.faire.shop_integration.backfill

import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreferenceTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResultsTable
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import java.time.Instant

internal object RepublishStrandedAutoCreationBackfillQueries {
    fun findProductFacts(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): List<StrandedAutoCreationProductFacts> {
        val dbPosProducts = posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { ids ->
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, posLinkId)
                addIn(posProducts.id, ids)
            }.list()
        }
        val foundIds = dbPosProducts.map { it.id }
        val idsWithLiveOption = PosProductOptionQueries.findIdsByProductIds(
            session = session,
            posLinkId = posLinkId,
            productIds = foundIds,
            chunkSize = ReadSession.BATCH_FETCH_CHUNK_SIZE,
        ).keys
        val idsWithMatchedLiveOption = findIdsWithMatchedLiveOption(session, brandLinkId, foundIds)
        val idsWithAnyMatch = findIdsWithAnyMatch(session, brandLinkId, foundIds)
        val idsWithIgnoredFaireOptionSku = findIdsWithIgnoredFaireOptionSku(session, brandLinkId, posLinkId, foundIds)
        val idsWithDoNotImportPreference = findIdsWithDoNotImportPreference(session, posLinkId, foundIds)
        val idsWithTooManyVariants = findIdsWithTooManyVariants(session, foundIds)

        return dbPosProducts.map { dbPosProduct ->
            StrandedAutoCreationProductFacts(
                posProductId = dbPosProduct.id,
                deleted = dbPosProduct.deleted,
                status = dbPosProduct.status,
                createdAt = Instant.ofEpochMilli(dbPosProduct.createdAt.millis),
                hasLiveOption = dbPosProduct.id in idsWithLiveOption,
                hasMatchedLiveOption = dbPosProduct.id in idsWithMatchedLiveOption,
                hasAnyMatch = dbPosProduct.id in idsWithAnyMatch,
                hasIgnoredFaireOptionWithSameSku = dbPosProduct.id in idsWithIgnoredFaireOptionSku,
                hasDoNotImportPreference = dbPosProduct.id in idsWithDoNotImportPreference,
                hasTooManyVariants = dbPosProduct.id in idsWithTooManyVariants,
            )
        }
    }

    private fun findIdsWithMatchedLiveOption(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        return posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { ids ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val posProductOptions = join(matches.pos_product_option)
                addEq(matches.brand_link, brandLinkId)
                addEq(matches.match_status, MatchStatus.MATCHED)
                addEq(posProductOptions.deleted, false)
                addIn(posProductOptions.product.foreignKey, ids)
                project(posProductOptions.product.foreignKey)
            }.set()
        }
    }

    private fun findIdsWithAnyMatch(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        return posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { ids ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val posProductOptions = join(matches.pos_product_option)
                addEq(matches.brand_link, brandLinkId)
                addIn(posProductOptions.product.foreignKey, ids)
                project(posProductOptions.product.foreignKey)
            }.set()
        }
    }

    private fun findIdsWithIgnoredFaireOptionSku(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        val posProductIdAndSkus = posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { ids ->
            session.createYawnProjectedCriteria(DbPosProductOptionTable) { posProductOptions ->
                addEq(posProductOptions.pos_link_id, posLinkId)
                addEq(posProductOptions.deleted, false)
                addIn(posProductOptions.product, ids)
                addIsNotNull(posProductOptions.sku)
                addNotEq(posProductOptions.sku, "")
                project(YawnProjections.pair(posProductOptions.product.foreignKey, posProductOptions.sku))
            }.list()
        }
        val skus = posProductIdAndSkus.mapNotNullToSet { it.second }
        val ignoredSkus = skus.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { skuChunk ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val faireProductOptions = join(matches.faire_product_option)
                addEq(matches.brand_link, brandLinkId)
                addEq(matches.match_status, MatchStatus.IGNORED)
                addIn(faireProductOptions.sku, skuChunk)
                project(faireProductOptions.sku)
            }.set()
        }
        return posProductIdAndSkus.filter { it.second in ignoredSkus }.mapToSet { it.first }
    }

    private fun findIdsWithDoNotImportPreference(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        return posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { ids ->
            session.createYawnProjectedCriteria(DbPosProductImportPreferenceTable) { preferences ->
                addEq(preferences.posLinkId, posLinkId)
                addIn(preferences.posProduct, ids)
                addEq(preferences.importToFaire, false)
                addEq(preferences.setByUser, true)
                project(preferences.posProduct.foreignKey)
            }.set()
        }
    }

    private fun findIdsWithTooManyVariants(
        session: ReadSession,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        return posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMapTo(mutableSetOf()) { ids ->
            session.createYawnProjectedCriteria(DbShopifyPosProductValidationResultsTable) { validationResults ->
                addIn(validationResults.posProduct, ids)
                addOr(
                    YawnRestrictions.eq(validationResults.productHasMoreThanThreeVariants, true),
                    YawnRestrictions.eq(validationResults.productHasMoreThanMaxSupportedOptions, true),
                )
                project(validationResults.posProduct.foreignKey)
            }.set()
        }
    }
}
