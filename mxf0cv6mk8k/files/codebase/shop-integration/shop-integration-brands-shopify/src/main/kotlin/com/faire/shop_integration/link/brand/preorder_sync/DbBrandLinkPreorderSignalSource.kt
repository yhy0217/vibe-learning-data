package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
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
@Table(name = "brand_link_preorder_signal_sources")
@TagProductArea(ProductArea.PREORDERS)
internal class DbBrandLinkPreorderSignalSource : DbEntity, DbTimestampedEntity {
    internal constructor(
        dbPreorderSyncSetting: DbBrandLinkPreorderSyncSetting,
        source: PreorderSignalSource,
    ) : super() {
        this.preorderSyncSetting = dbPreorderSyncSetting
        this.source = source
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkPreorderSignalSource>

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var preorderSyncSetting: DbBrandLinkPreorderSyncSetting
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var source: PreorderSignalSource
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbPreorderSyncSetting: DbBrandLinkPreorderSyncSetting,
            source: PreorderSignalSource,
        ): DbBrandLinkPreorderSignalSource {
            return session.save(
                DbBrandLinkPreorderSignalSource(
                    dbPreorderSyncSetting = dbPreorderSyncSetting,
                    source = source,
                ),
            )
        }
    }
}
