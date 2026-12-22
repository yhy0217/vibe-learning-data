package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.phone.PhoneNumber
import com.faire.proto.data.StateOrProvince
import com.faire.retailers.knowledge_graph.RetailerGooglePlaceEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_google_places")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbRetailerGooglePlace :
    DbEntity,
    DbReplicatedEntity<RetailerGooglePlaceEvent>,
    DbCompositeKeyEntity<DbRetailerGooglePlace.RetailerGooglePlaceId, DbRetailerGooglePlace> {

    @Embeddable
    internal data class RetailerGooglePlaceId(
        @Column(nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false)
        var retailerStoreToken: Token<RETAILER_STORE>,
    ) : CompositeId<DbRetailerGooglePlace> {
        override val id: Id<DbRetailerGooglePlace>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerGooglePlaceId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column
    @SerializeAsJson
    var placeTypes: List<String>? = null
        protected set

    @Column
    var inferredStyleQuizStoreType: String? = null
        protected set

    @Column
    var postalCode: String? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var state: LegacyStateOrProvince? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var country: Country? = null
        protected set

    @Column
    var phoneNumber: PhoneNumber? = null
        protected set

    @Column
    var websiteUrl: String? = null
        protected set

    @Column
    var googlePlaceId: String? = null
        protected set

    @Column
    @SerializeAsJson
    var googleStoreTypes: List<String>? = null
        protected set

    @Column
    var primaryGoogleStoreType: String? = null
        protected set

    @Column
    var googleStoreTypeForStyleQuizStoreType: String? = null
        protected set

    @Column
    lateinit var createdAt: DateTime
        protected set

    @Column
    lateinit var updatedAt: DateTime
        protected set

    // Convenience properties to access the composite key fields
    val retailerToken: Token<RETAILER>
        get() = cid.retailerToken

    val retailerStoreToken: Token<RETAILER_STORE>
        get() = cid.retailerStoreToken

    override fun initialize(session: WriteSession, event: RetailerGooglePlaceEvent) {
        this.cid = RetailerGooglePlaceId(event.retailerToken, event.retailerStoreToken)
    }

    override fun sync(event: RetailerGooglePlaceEvent) {
        placeTypes = event.placeTypes
        inferredStyleQuizStoreType = event.inferredStyleQuizStoreType
        googlePlaceId = event.googlePlaceId
        googleStoreTypes = event.googleStoreTypes
        primaryGoogleStoreType = event.primaryGoogleStoreType
        googleStoreTypeForStyleQuizStoreType = event.googleStoreTypeForStyleQuizStoreType
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        sourceVersion = event.version
    }
}
