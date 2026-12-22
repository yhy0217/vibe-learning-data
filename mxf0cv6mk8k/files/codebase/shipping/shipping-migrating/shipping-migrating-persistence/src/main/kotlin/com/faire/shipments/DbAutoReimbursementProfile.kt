package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.AutoReimbursementProfile
import com.faire.proto.shipping.AutoReimbursementProfile.State
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "auto_reimbursement_profiles")
@Table(name = "auto_reimbursement_profiles")
@LoggedEntity
class DbAutoReimbursementProfile :
    DbTimestampedEntity,
    DbExposedEntity<BRAND>,
    Wireable<AutoReimbursementProfile>,
    PublishableEntity<AutoReimbursementProfileEvent> {

    @get:Transient
    override val id: Id<DbAutoReimbursementProfile>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(name = "brand_token", updatable = false, nullable = false)
    override lateinit var token: Token<BRAND>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: State
        protected set

    fun setState(session: WriteSession, newState: State) {
        this.state = newState
    }

    override fun getEvent(wireAdapter: WireAdapter): AutoReimbursementProfileEvent {
        return AutoReimbursementProfileEvent(
            token = this.token,
            version = version,
            state = state,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): AutoReimbursementProfile {
        return AutoReimbursementProfile(
            brandToken = this.token.id,
            state = this.state,
        )
    }

    private constructor(brandToken: Token<BRAND>, state: State) : super() {
        this.token = brandToken
        this.state = state
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            state: State,
        ): DbAutoReimbursementProfile {
            return session.save(
                DbAutoReimbursementProfile(
                    brandToken = brandToken,
                    state = state,
                ),
            )
        }
    }
}
