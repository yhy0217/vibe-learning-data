package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.languages.Language
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.retailers.style_quiz.GoogleStoreTypeLocalizedDataEvent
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
@Table(name = "google_store_types")
@TagProductArea(ProductArea.RETAILER_STYLE_QUIZ)
internal class DbGoogleStoreType :
    DbExposedEntity<GOOGLE_STORE_TYPE>,
    DbReplicatedEntity<GoogleStoreTypeEvent>,
    DbLocalizableEntity<DbGoogleStoreType.DbLocalizedData> {

    @Transient
    override val id: Id<DbGoogleStoreType> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<GOOGLE_STORE_TYPE>
        protected set

    @Column(nullable = false)
    lateinit var googleStoreType: String
        protected set

    @Column
    var googleStoreTypePluralForm: String? = null
        protected set

    @Column
    var slug: String? = null
        protected set

    @Column(nullable = false)
    var active: Boolean = true
        protected set

    /**
     * List of continent codes where this Google Store Type is active.
     * E.g., ["NA", "EU"]
     */
    @Column(length = 1000)
    @SerializeAsJson
    var activeInContinents: List<String> = listOf()
        protected set

    @Column
    var globalRetailerCount: Long = 0
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "google_store_type_token", referencedColumnName = "token")
    override var localizedData = mutableListOf<DbLocalizedData>()

    override fun initialize(session: WriteSession, event: GoogleStoreTypeEvent) {
        token = event.token
    }

    override fun sync(event: GoogleStoreTypeEvent) {
        googleStoreType = event.googleStoreType
        googleStoreTypePluralForm = event.googleStoreTypePluralForm
        // Copy the source table's persisted slug verbatim — null until the backfill republishes the
        // row's event — so the replica can never drift from the source.
        slug = event.slug
        active = event.active
        activeInContinents = event.activeInContinents
        globalRetailerCount = event.globalRetailerCount
        sourceVersion = event.version
    }

    @YawnEntity
    @Entity
    @Table(name = "google_store_types_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<GoogleStoreTypeLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {

        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "google_store_type_token", nullable = false)
            var googleStoreTypeToken: Token<GOOGLE_STORE_TYPE>,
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
            name = "google_store_type_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var googleStoreType: DbGoogleStoreType

        @Column
        var googleStoreTypeTranslation: String? = null
            protected set

        @Column
        var googleStoreTypePluralFormTranslation: String? = null
            protected set

        override var country: Country?
            get() = cid.localeId.country
            set(value) {}

        override var language: Language
            get() = cid.localeId.language
            set(value) {}

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: GoogleStoreTypeLocalizedDataEvent) {
            sourceVersion = event.version
            googleStoreTypeTranslation = event.googleStoreTypeTranslation?.text
            googleStoreTypePluralFormTranslation = event.googleStoreTypePluralFormTranslation?.text
        }

        override fun initialize(session: WriteSession, event: GoogleStoreTypeLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                googleStoreTypeToken = event.parentToken,
            )
        }
    }
}
