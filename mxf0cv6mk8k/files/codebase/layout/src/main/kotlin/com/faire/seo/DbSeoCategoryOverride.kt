package com.faire.seo

import com.faire.common.Token
import com.faire.common.TokenType.SEO_CATEGORY_OVERRIDES
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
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
@Table(name = "seo_category_overrides")
internal class DbSeoCategoryOverride :
    DbTimestampedEntity(),
    DbEntity,
    DbExposedEntity<SEO_CATEGORY_OVERRIDES>,
    DbLocalizableEntity<DbSeoCategoryOverride.DbLocalizedData>,
    DbReplicatedEntity<SeoCategoryOverridesEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbSeoCategoryOverride> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SEO_CATEGORY_OVERRIDES>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false)
    lateinit var categoryPathIdentifier: String
        protected set

    /**
     * Standard override (`CategoryNameConfiguration.STANDARD_OVERRIDE` / `category_name_override`).
     */
    @Column
    lateinit var categoryNameOverride: String
        protected set

    /**
     * Template override (`CategoryNameConfiguration.TEMPLATE_OVERRIDE` / `category_name_override_v2`).
     */
    @Column
    lateinit var categoryNameOverrideV2: String
        protected set

    @Column
    var navigationPath: String? = ""
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "seo_category_override_token", referencedColumnName = "token")
    override val localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: SeoCategoryOverridesEvent) {
        this.categoryNameOverride = event.categoryNameOverride
        this.categoryNameOverrideV2 = event.categoryNameOverrideV2
        this.categoryPathIdentifier = event.categoryPathIdentifier
        this.navigationPath = event.navigationPath
        this.deleted = event.deleted
        this.sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: SeoCategoryOverridesEvent) {
        this.token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "seo_category_overrides_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<SeoCategoryOverridesLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {

        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "seo_category_override_token", nullable = false)
            var seoCategoryOverrideToken: Token<SEO_CATEGORY_OVERRIDES>,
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
            name = "seo_category_override_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var seoCategoryOverride: DbSeoCategoryOverride

        @Column
        var categoryNameOverride: String? = null
            protected set

        @Column
        var categoryNameOverrideV2: String? = null
            protected set

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: SeoCategoryOverridesLocalizedDataEvent) {
            val translationV1 = event.categoryNameOverrideTranslation
            categoryNameOverride = if (
                translationV1.state == Translation.State.TRANSLATED && !translationV1.source.isMachineTranslation()
            ) {
                translationV1.text
            } else {
                null
            }

            val translationV2 = event.categoryNameOverrideV2Translation
            categoryNameOverrideV2 = if (
                translationV2 != null &&
                translationV2.state == Translation.State.TRANSLATED &&
                !translationV2.source.isMachineTranslation()
            ) {
                translationV2.text
            } else {
                null
            }

            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: SeoCategoryOverridesLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                seoCategoryOverrideToken = event.parentToken,
            )
        }
    }
}
