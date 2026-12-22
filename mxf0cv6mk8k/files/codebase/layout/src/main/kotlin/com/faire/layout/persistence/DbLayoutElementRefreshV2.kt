package com.faire.layout.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.layout.persistence.DbLayoutElementRefreshV2.LayoutElementRefreshV2Id
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.yawn.YawnEntity
import org.hibernate.ObjectNotFoundException
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "layout_element_refreshes_v2")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
class DbLayoutElementRefreshV2 : DbCompositeKeyEntity<LayoutElementRefreshV2Id, DbLayoutElementRefreshV2> {
    @Embeddable
    data class LayoutElementRefreshV2Id(
        @Column(updatable = false, nullable = false)
        var identifier: String,

        @Column(updatable = false, nullable = false)
        @Enumerated(EnumType.STRING)
        var displayPage: DisplayPage,

        @Column(updatable = false, nullable = false)
        var region: String,

        @Transient
        override val id: Id<DbLayoutElementRefreshV2> = Id.of(0),
    ) : CompositeId<DbLayoutElementRefreshV2>

    @EmbeddedId
    override lateinit var cid: LayoutElementRefreshV2Id
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var lastRefresh: DateTime

    companion object {
        fun updateOrCreate(
            session: WriteSession,
            identifier: String,
            displayPage: DisplayPage,
            region: String,
            lastRefresh: DateTime,
        ) {
            try {
                val dbLayoutElementRefresh = session.load(
                    clazz = DbLayoutElementRefreshV2::class.java,
                    primaryKey = LayoutElementRefreshV2Id(identifier, displayPage, region),
                )

                dbLayoutElementRefresh.lastRefresh = lastRefresh

                session.update(dbLayoutElementRefresh)
            } catch (e: ObjectNotFoundException) {
                val dbLayoutElementRefresh = DbLayoutElementRefreshV2().apply {
                    this.cid = LayoutElementRefreshV2Id(identifier, displayPage, region)
                    this.lastRefresh = lastRefresh
                }
                session.save(dbLayoutElementRefresh)
            }
        }

        fun get(
            session: ReadSession,
            identifier: String,
            displayPage: DisplayPage,
            region: String,
        ): DbLayoutElementRefreshV2? {
            return session.get(
                clazz = DbLayoutElementRefreshV2::class.java,
                primaryKey = LayoutElementRefreshV2Id(identifier, displayPage, region),
            )
        }
    }
}
