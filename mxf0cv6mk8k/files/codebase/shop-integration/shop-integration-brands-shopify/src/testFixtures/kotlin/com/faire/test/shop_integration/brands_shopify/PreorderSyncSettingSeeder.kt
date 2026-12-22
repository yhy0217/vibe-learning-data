package com.faire.test.shop_integration.brands_shopify

import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderKeyword
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderSyncSetting
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingValues
import com.faire.shop_integration.link.brand.preorder_sync.SellingPlanMatchHandling
import jakarta.inject.Inject

internal class PreorderSyncSettingSeeder @Inject internal constructor(
    private val preorderSyncSettingFactory: DbBrandLinkPreorderSyncSetting.Factory,
    private val signalSourceFactory: DbBrandLinkPreorderSignalSource.Factory,
    private val keywordFactory: DbBrandLinkPreorderKeyword.Factory,
) {
    fun seed(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        mode: PreorderProductSyncMode,
        keywordsBySource: Map<PreorderSignalSource, List<String>>,
        deletedKeywords: Set<String> = setOf(),
        missingShipWindowHandling: PreorderMissingShipWindowHandling? = null,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null,
        defaultShipWindowEndDaysAfterStart: Int? = null,
        orderDeadline: PreorderOrderDeadline? = null,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
        sellingPlanMatchHandling: SellingPlanMatchHandling? = null,
    ) {
        val dbSetting = preorderSyncSettingFactory.create(
            session = session,
            dbBrandLink = dbBrandLink,
            values = PreorderSyncSettingValues(
                preorderProductSyncMode = mode,
                unsupportedPreorderSourceFeedback = null,
                missingShipWindowHandling = missingShipWindowHandling,
                defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
                defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
                orderDeadline = orderDeadline,
                orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            ),
        )
        for ((source, keywords) in keywordsBySource) {
            val dbSignalSource = signalSourceFactory.create(session, dbSetting, source)
            for (keyword in keywords) {
                val dbKeyword = keywordFactory.create(session, dbSignalSource, keyword)
                if (keyword in deletedKeywords) {
                    dbKeyword.deleted = true
                    session.update(dbKeyword)
                }
            }
        }
    }
}
