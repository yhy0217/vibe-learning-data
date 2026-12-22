package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.USER
import com.faire.common.initial
import com.faire.core.cache.WireAdapter
import com.faire.core.email.EmailAddress
import com.faire.core.event.DbReplicatedEntity
import com.faire.images.LetterImages
import com.faire.localization.LocaleKey
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.users.UserEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "users")
@IdClass(DbUser.PrimaryKey::class)
internal class DbUser : DbReplicatedEntity<UserEvent>, DbExposedEntity<USER> {
    @Transient
    override val id: Id<DbUser> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbUser> {
        @Column
        private lateinit var token: Token<USER>
    }

    @javax.persistence.Id
    override lateinit var token: Token<USER>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @SerializeAsJson
    var addressCountries: Set<Country> = setOf()
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var localeKey: LocaleKey? = null

    @Column
    lateinit var emailAddress: EmailAddress

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_image_token")
    var profileImage: DbImage? = null

    @Column
    lateinit var firstName: String

    @Column
    lateinit var lastName: String

    val defaultProfileImage: Image
        get() = LetterImages.getImageForLetter(firstName.initial())

    @Column
    var fullName: String? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_token")
    val accountUsers: MutableList<DbAccountUser> = mutableListOf()

    @Column
    var defaultShippingAddressToken: Token<ADDRESS>? = null

    override fun sync(event: UserEvent) {
        token = event.token
        localeKey = event.localeKey
        addressCountries = event.addressCountries
        emailAddress = event.emailAddress
        firstName = event.firstName
        lastName = event.lastName
        fullName = event.validFullName
        defaultShippingAddressToken = event.defaultShippingAddressToken
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: UserEvent,
    ) {
        syncProfileImage(session, event.profileImage)
    }

    override fun initialize(session: WriteSession, event: UserEvent) = Unit

    fun getProfileImageOrDefault(wireAdapter: WireAdapter): Image {
        return profileImage?.let { wireAdapter.toWire(it) } ?: defaultProfileImage
    }

    // We don't delete images that are detached from the user here so this may create some orphaned images in the DB,
    // but we can always write a task to clean them up periodically if it becomes an issue.
    // Backend doesn't do much to delete orphaned images either.
    private fun syncProfileImage(session: WriteSession, newProfileImage: Image?) {
        profileImage = if (newProfileImage != null) {
            DbImage.Factory.maybeCreate(session, newProfileImage)
        } else {
            null
        }
    }
}
