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
@Table(name = "brand_link_preorder_keywords")
@TagProductArea(ProductArea.PREORDERS)
internal class DbBrandLinkPreorderKeyword : DbEntity, DbTimestampedEntity {
    internal constructor(
        dbPreorderSignalSource: DbBrandLinkPreorderSignalSource,
        keyword: String,
    ) : super() {
        this.preorderSignalSource = dbPreorderSignalSource
        this.keyword = keyword
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkPreorderKeyword>

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var preorderSignalSource: DbBrandLinkPreorderSignalSource
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var keyword: String
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbPreorderSignalSource: DbBrandLinkPreorderSignalSource,
            keyword: String,
        ): DbBrandLinkPreorderKeyword {
            return session.save(
                DbBrandLinkPreorderKeyword(
                    dbPreorderSignalSource = dbPreorderSignalSource,
                    keyword = keyword,
                ),
            )
        }
    }
}
