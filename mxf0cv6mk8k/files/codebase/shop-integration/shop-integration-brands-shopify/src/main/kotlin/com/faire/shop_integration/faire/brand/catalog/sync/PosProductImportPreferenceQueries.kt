package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreferenceTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.yawn.query.YawnRestrictions

internal object PosProductImportPreferenceQueries {
    fun findAllByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): List<DbPosProductImportPreference> {
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            addEq(preferences.posLinkId, posLinkId)
        }.list()
    }

    fun findAllRequestedByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): List<DbPosProductImportPreference> {
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            addEq(preferences.posLinkId, posLinkId)
            addEq(preferences.state, PosProductImportPreferenceState.REQUESTED)
        }.list()
    }

    fun getByPosProductId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        posProductId: Id<DbPosProduct>,
    ): DbPosProductImportPreference? {
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            addEq(preferences.posLinkId, posLinkId)
            addEq(preferences.posProduct, posProductId)
        }.uniqueResult()
    }

    fun findAllPosProductExternalIdsWithoutImportPreference(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        posProductExternalIds: Set<String>,
    ): List<String> {
        val posProductExternalIdsWithImportPreference =
            session.createYawnProjectedCriteria(DbPosProductImportPreferenceTable) { preferences ->
                val posProducts = join(preferences.posProduct)
                addEq(preferences.posLinkId, posLinkId)
                addIn(posProducts.external_id, posProductExternalIds)
                project(posProducts.external_id)
            }.set()

        return posProductExternalIds.filterNot { it in posProductExternalIdsWithImportPreference }
    }

    fun findAllRequestedByPosProductExternalIds(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        posProductExternalIds: Set<String>,
    ): List<DbPosProductImportPreference> {
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            val posProducts = join(preferences.posProduct)
            addEq(preferences.posLinkId, posLinkId)
            addIn(posProducts.external_id, posProductExternalIds)
            addEq(preferences.state, PosProductImportPreferenceState.REQUESTED)
        }.list()
    }

    fun findAllByPosProductExternalIds(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        posProductExternalIds: Set<String>,
    ): List<DbPosProductImportPreference> {
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            val posProducts = join(preferences.posProduct)
            addEq(preferences.posLinkId, posLinkId)
            addIn(posProducts.external_id, posProductExternalIds)
        }.list()
    }

    fun findAllRequestedImportToFaireByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        isScheduledSalesChannelRemoval: Boolean,
    ): List<DbPosProductImportPreference> {
        // This query is used after removing the sales channels in the AutoSync migration to fetch all "import to faire"
        // preferences for a pos link so they can be marked as PROCESSED.
        //
        // All "import to faire" preferences is the set of:
        // 1. importToFaire = true and setByUser = true
        // -> the user manually modified a product's import preference so that it should be imported; OR
        // 2. importToFaire = false and setByUser = false
        // -> this import preference was created automatically when they completed migration stage
        // IMPORT_PREFERENCE_SETUP_FINISHED. If the user takes no action, the default value we show in the UI is for the
        // products to be imported, so we should consider this product to be an import preference.
        return session.createYawnCriteria(DbPosProductImportPreferenceTable) { preferences ->
            addEq(preferences.posLinkId, posLinkId)
            if (!isScheduledSalesChannelRemoval) {
                addOr(
                    YawnRestrictions.and(
                        YawnRestrictions.eq(preferences.importToFaire, true),
                        YawnRestrictions.eq(preferences.setByUser, true),
                    ),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(preferences.importToFaire, false),
                        YawnRestrictions.eq(preferences.setByUser, false),
                    ),
                )
            }
            addEq(preferences.state, PosProductImportPreferenceState.REQUESTED)
        }.list()
    }
}
