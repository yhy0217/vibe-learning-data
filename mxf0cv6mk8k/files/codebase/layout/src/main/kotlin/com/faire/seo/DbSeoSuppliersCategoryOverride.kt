package com.faire.seo

import com.faire.common.Token
import com.faire.common.TokenType.SEO_SUPPLIER_OVERRIDES
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import java.io.Serializable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "seo_suppliers_category_overrides")
internal class DbSeoSuppliersCategoryOverride :
    DbTimestampedEntity(),
    DbEntity,
    DbExposedEntity<SEO_SUPPLIER_OVERRIDES>,
    DbLocalizableEntity<DbSeoSuppliersCategoryOverride.DbLocalizedData>,
    DbReplicatedEntity<SeoSuppliersCategoryOverrideEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbSeoSuppliersCategoryOverride> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SEO_SUPPLIER_OVERRIDES>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false)
    lateinit var categoryPathIdentifier: String
        protected set

    @Column
    lateinit var nameOverride: String
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "seo_suppliers_category_override_token", referencedColumnName = "token")
    override val localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: SeoSuppliersCategoryOverrideEvent) {
        this.categoryPathIdentifier = event.categoryPathIdentifier
        this.nameOverride = event.nameOverride
        this.deleted = event.deleted
        this.sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: SeoSuppliersCategoryOverrideEvent) {
        this.token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "seo_suppliers_category_overrides_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<SeoSuppliersCategoryOverridesLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {

        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "seo_suppliers_category_override_token", nullable = false)
            var seoSuppliersCategoryOverrideToken: Token<SEO_SUPPLIER_OVERRIDES>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(
            name = "seo_suppliers_category_override_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var seoSuppliersCategoryOverride: DbSeoSuppliersCategoryOverride

        @Column
        var nameOverride: String? = null
            protected set

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: SeoSuppliersCategoryOverridesLocalizedDataEvent) {
            nameOverride = event.categoryNameOverrideTranslation.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: SeoSuppliersCategoryOverridesLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                seoSuppliersCategoryOverrideToken = event.parentToken,
            )
        }
    }
}
