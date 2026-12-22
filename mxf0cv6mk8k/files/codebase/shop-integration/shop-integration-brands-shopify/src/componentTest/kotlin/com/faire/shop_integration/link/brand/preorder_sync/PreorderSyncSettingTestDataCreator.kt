package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject

internal class PreorderSyncSettingTestDataCreator @Inject constructor(
    private val brandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>,
    private val transactor: Transactor,
    private val preorderSyncSettingFactory: DbBrandLinkPreorderSyncSetting.Factory,
    private val signalSourceFactory: DbBrandLinkPreorderSignalSource.Factory,
    private val keywordFactory: DbBrandLinkPreorderKeyword.Factory,
) {
    fun createBrandLinkId(shopifyStoreId: String): Id<DbBrandLink> {
        return brandLinkTesterBuilder.get()
            .shopifyStoreId(shopifyStoreId)
            .buildBrandTester()
            .getBrandLinkId()
    }

    fun createSetting(
        brandLinkId: Id<DbBrandLink>,
        preorderProductSyncMode: PreorderProductSyncMode = PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
        unsupportedPreorderSourceFeedback: String? = null,
        missingShipWindowHandling: PreorderMissingShipWindowHandling? = null,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null,
        defaultShipWindowEndDaysAfterStart: Int? = null,
        orderDeadline: PreorderOrderDeadline? = null,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
        sellingPlanMatchHandling: SellingPlanMatchHandling? = null,
    ): Id<DbBrandLinkPreorderSyncSetting> {
        return transactor.callPrimary { session ->
            preorderSyncSettingFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                values = PreorderSyncSettingValues(
                    preorderProductSyncMode = preorderProductSyncMode,
                    unsupportedPreorderSourceFeedback = unsupportedPreorderSourceFeedback,
                    missingShipWindowHandling = missingShipWindowHandling,
                    defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
                    defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
                    orderDeadline = orderDeadline,
                    orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
                    sellingPlanMatchHandling = sellingPlanMatchHandling,
                ),
            ).id
        }
    }

    fun addSignalSource(
        settingId: Id<DbBrandLinkPreorderSyncSetting>,
        source: PreorderSignalSource,
        keywords: List<String> = listOf(),
    ): Id<DbBrandLinkPreorderSignalSource> {
        return transactor.callPrimary { session ->
            val dbSignalSource = signalSourceFactory.create(
                session = session,
                dbPreorderSyncSetting = session.load(settingId),
                source = source,
            )
            for (keyword in keywords) {
                keywordFactory.create(session = session, dbPreorderSignalSource = dbSignalSource, keyword = keyword)
            }
            dbSignalSource.id
        }
    }

    fun softDeleteSignalSource(signalSourceId: Id<DbBrandLinkPreorderSignalSource>) {
        transactor.callPrimary { session ->
            val dbSignalSource = session.load(signalSourceId)
            dbSignalSource.deleted = true
            session.update(dbSignalSource)
        }
    }

    fun softDeleteKeyword(signalSourceId: Id<DbBrandLinkPreorderSignalSource>, keyword: String) {
        transactor.callPrimary { session ->
            val dbKeyword = session.createYawnCriteria(DbBrandLinkPreorderKeywordTable) { keywords ->
                addEq(keywords.preorderSignalSource.foreignKey, signalSourceId)
                addEq(keywords.keyword, keyword)
            }.uniqueResult()!!
            dbKeyword.deleted = true
            session.update(dbKeyword)
        }
    }
}
