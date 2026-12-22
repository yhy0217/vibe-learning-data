package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.capitalizeWords
import com.faire.core.email.EmailAddress
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.languages.Language
import com.faire.users.UserEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "users")
internal class DbUser internal constructor() :
    DbReplicatedEntity<UserEvent>,
    DbExposedEntity<USER> {
    @Transient
    override val id: Id<DbUser> = Id.of(0)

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
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    var defaultShippingAddressToken: Token<ADDRESS>? = null
        protected set

    @Column(nullable = false)
    var firstName: String = ""
        protected set

    @Column
    var emailAddress: EmailAddress? = null
        protected set

    @Transient
    var retailersWithChangedContact: List<Token<RETAILER>> = listOf()
        protected set

    val firstNameCapitalized: String
        get() = firstName.capitalizeWords()

    @Column
    @Enumerated(EnumType.STRING)
    private var language: Language = Language.ENG

    @Column
    @Enumerated(EnumType.STRING)
    private var localeCountry: Country? = null

    var localeKey: LocaleKey
        get() = LocaleKey(localeCountry, language)
        set(value) {
            language = value.language
            localeCountry = value.country
        }

    override fun sync(event: UserEvent) {
        val previousEmail = emailAddress?.emailAddress
        val previousRetailer = retailerToken

        sourceVersion = event.version
        retailerToken = event.retailerToken
        defaultShippingAddressToken = event.defaultShippingAddressToken
        firstName = event.firstName
        emailAddress = event.emailAddress
        localeKey = event.localeKey

        val contactChanged = previousEmail != emailAddress?.emailAddress || previousRetailer != retailerToken
        retailersWithChangedContact = if (contactChanged) listOfNotNull(previousRetailer, retailerToken) else listOf()
    }

    override fun initialize(session: WriteSession, event: UserEvent) {
        token = event.token
    }
}
