package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.User
import com.faire.users.UserEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "users")
class DbCatalogUser :
    DbReplicatedEntity<UserEvent>,
    DbExposedEntity<USER>,
    SerializableForHibernateBugHHH7668 {

    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogUser>
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<USER>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var localeKey: LocaleKey? = null
        protected set

    @Column
    var active: Boolean = false
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var type: User.Type? = null
        protected set

    @Column
    var fullName: String? = null
        protected set

    override fun sync(event: UserEvent) {
        token = event.token
        localeKey = event.localeKey
        active = event.active
        type = event.type
        fullName = event.validFullName
    }

    override fun initialize(session: WriteSession, event: UserEvent) {
        this.id = Id.generate()
    }
}
