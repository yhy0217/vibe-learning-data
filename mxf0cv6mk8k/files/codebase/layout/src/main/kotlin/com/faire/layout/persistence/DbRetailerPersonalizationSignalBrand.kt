package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_PERSONALIZATION_SIGNALS
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "retailer_personalization_signal_brands")
@Table(name = "retailer_personalization_signal_brands")
internal class DbRetailerPersonalizationSignalBrand :
    DbTimestampedEntity,
    DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerPersonalizationSignalBrand>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var retailerPersonalizationSignalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    private constructor(
        signalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>,
        brandToken: Token<BRAND>,
    ) : super() {
        id = Id.generate()
        retailerPersonalizationSignalToken = signalToken
        this.brandToken = brandToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            signalToken: Token<RETAILER_PERSONALIZATION_SIGNALS>,
            event: RetailerPersonalizationSignalsEvent.BrandEvent,
        ): DbRetailerPersonalizationSignalBrand {
            return session.save(
                DbRetailerPersonalizationSignalBrand(
                    signalToken = signalToken,
                    brandToken = event.brandToken,
                ),
            )
        }
    }
}
