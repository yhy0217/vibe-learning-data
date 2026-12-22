package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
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
import javax.persistence.Table
import javax.persistence.Version

@LoggedEntity
@Entity
@YawnEntity
@Table(name = "brand_link_preorder_sync_settings")
@TagProductArea(ProductArea.PREORDERS)
internal class DbBrandLinkPreorderSyncSetting : DbEntity, DbTimestampedEntity {
    internal constructor(dbBrandLink: DbBrandLink, values: PreorderSyncSettingValues) : super() {
        this.brandLink = dbBrandLink
        update(values)
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkPreorderSyncSetting>

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var preorderProductSyncMode: PreorderProductSyncMode

    @Column
    var unsupportedPreorderSourceFeedback: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var missingShipWindowHandling: PreorderMissingShipWindowHandling? = null

    @Column
    var defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null

    @Column
    var defaultShipWindowEndDaysAfterStart: Int? = null

    @Column
    @Enumerated(EnumType.STRING)
    var orderDeadline: PreorderOrderDeadline? = null

    @Column
    var orderDeadlineDaysBeforeShipWindow: Int? = null

    @Column
    @Enumerated(EnumType.STRING)
    var sellingPlanMatchHandling: SellingPlanMatchHandling? = null

    fun update(values: PreorderSyncSettingValues) {
        preorderProductSyncMode = values.preorderProductSyncMode
        unsupportedPreorderSourceFeedback = values.unsupportedPreorderSourceFeedback
        missingShipWindowHandling = values.missingShipWindowHandling
        defaultShipWindowStartDaysAfterBecomingPreorder = values.defaultShipWindowStartDaysAfterBecomingPreorder
        defaultShipWindowEndDaysAfterStart = values.defaultShipWindowEndDaysAfterStart
        orderDeadline = values.orderDeadline
        orderDeadlineDaysBeforeShipWindow = values.orderDeadlineDaysBeforeShipWindow
        sellingPlanMatchHandling = values.sellingPlanMatchHandling
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            values: PreorderSyncSettingValues,
        ): DbBrandLinkPreorderSyncSetting {
            return session.save(DbBrandLinkPreorderSyncSetting(dbBrandLink = dbBrandLink, values = values))
        }
    }
}
