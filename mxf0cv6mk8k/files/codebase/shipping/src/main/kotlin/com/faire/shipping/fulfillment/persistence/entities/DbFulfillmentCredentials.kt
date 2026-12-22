package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CREDENTIALS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SecretString
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.shipments.FulfillmentCredentialsEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Database entity for storing authentication credentials for fulfillment vendors.
 *
 * This entity stores authentication tokens for fulfillment service providers
 * (e.g., ShipBob). The type of auth (OAuth tokens, API tokens, etc.) depends on the vendor.
 * If API tokens are used, they're stored in `accessToken`, and `refreshToken` is null.
 * For OAuth, both tokens are populated along with their expiration timestamps.
 */
@YawnEntity
@Entity
@Table(name = "fulfillment_credentials")
@IdClass(DbFulfillmentCredentials.PrimaryKey::class)
@LoggedEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentCredentials :
    DbTimestampedEntity,
    DbExposedEntity<FULFILLMENT_CREDENTIALS>,
    DbEntity,
    DbShippingMigratingReplicatedEntity<FulfillmentCredentialsEvent>,
    BrandOrRetailerTokenedMigratingEntity {
    private constructor(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        accessToken: SecretString,
        refreshToken: SecretString?,
        accessTokenExpiresAt: DateTime,
        refreshTokenExpiresAt: DateTime?,
        vendorChannelId: String?,
    ) : super() {
        this.token = Token.generate()
        this.brandToken = brandToken
        this.fulfillmentVendor = fulfillmentVendor
        this.accessToken = accessToken
        this.refreshToken = refreshToken
        this.accessTokenExpiresAt = accessTokenExpiresAt
        this.refreshTokenExpiresAt = refreshTokenExpiresAt
        this.vendorChannelId = vendorChannelId
    }

    override fun ownerToken(): Token<*> = brandToken

    override fun writeEnforcementEnabled(settings: Settings): Boolean = false

    override fun readEnforcementEnabled(settings: Settings): Boolean = false

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentCredentialsEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentCredentialsEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbFulfillmentCredentials> {
        @Column
        private lateinit var token: Token<FULFILLMENT_CREDENTIALS>

        override fun equals(other: Any?): Boolean {
            if (other !is PrimaryKey) return false
            return token == other.token
        }

        override fun hashCode(): Int = token.hashCode()
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_CREDENTIALS>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentCredentials>
        get() = Id.of(0)

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    /**
     * The access token used for authenticating API requests to the fulfillment vendor.
     * How the token is used depends on the vendor's authentication scheme.
     */
    @Column(length = 12000)
    @LoggedEntity.Skip
    var accessToken: SecretString? = null

    /**
     * The refresh token used to obtain new access tokens when they expire.
     * If the fulfillment vendor uses API tokens that do not expire, this will be `null`.
     */
    @Column(length = 512)
    @LoggedEntity.Skip
    var refreshToken: SecretString? = null

    /**
     * The expiration timestamp for the access token.
     * When the current time exceeds this timestamp, the access token needs to be refreshed using the refresh token.
     * If this is `null`, the access token does not expire.
     */
    @Column
    var accessTokenExpiresAt: DateTime? = null

    /**
     * The expiration timestamp for the refresh token.
     * When the refresh token expires, the user needs to re-authenticate with the fulfillment vendor.
     * If this is `null`, the refresh token does not expire.
     */
    @Column
    var refreshTokenExpiresAt: DateTime? = null

    /**
     * The timestamp of the last successful token refresh.
     */
    @Column
    var lastRefreshCompletedAt: DateTime? = null

    /**
     * The timestamp of the last failed token refresh attempt, if any.
     * If the token is subsequently refreshed successfully, this will be set back to `null`.
     */
    @Column
    var lastRefreshFailedAt: DateTime? = null

    @Column
    var unlinkedAt: DateTime? = null

    @Column
    var vendorChannelId: String? = null

    @Version
    @Column
    var version: Long = 0L
        protected set

    /**
     * Sets the tokens and expiration times after a successful refresh.
     *
     * The caller is responsible for saving the updated entity to the database by calling e.g. `session.save(...)`.
     */
    fun setCredentials(
        newAccessToken: SecretString,
        newRefreshToken: SecretString?,
        newAccessTokenExpiresAt: DateTime,
        newRefreshTokenExpiresAt: DateTime?,
        refreshTime: DateTime,
    ) {
        this.accessToken = newAccessToken
        this.accessTokenExpiresAt = newAccessTokenExpiresAt
        this.refreshToken = newRefreshToken
        this.refreshTokenExpiresAt = newRefreshTokenExpiresAt
        this.lastRefreshCompletedAt = refreshTime

        // Since we're marking the refresh as successful, clear any previous failure timestamp.
        this.lastRefreshFailedAt = null
    }

    /**
     * Records a failed refresh attempt.
     */
    fun recordRefreshFailure(failureTime: DateTime) {
        lastRefreshFailedAt = failureTime
    }

    fun unlink(unlinkedAt: DateTime) {
        this.unlinkedAt = unlinkedAt
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            fulfillmentVendor: FulfillmentVendor,
            accessToken: SecretString,
            refreshToken: SecretString?,
            accessTokenExpiresAt: DateTime,
            refreshTokenExpiresAt: DateTime?,
            vendorChannelId: String? = null,
        ): DbFulfillmentCredentials {
            return session.save(
                DbFulfillmentCredentials(
                    brandToken = brandToken,
                    fulfillmentVendor = fulfillmentVendor,
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    accessTokenExpiresAt = accessTokenExpiresAt,
                    refreshTokenExpiresAt = refreshTokenExpiresAt,
                    vendorChannelId = vendorChannelId,
                ),
            )
        }

        fun createOrUpdate(
            session: WriteSession,
            brandToken: Token<BRAND>,
            fulfillmentVendor: FulfillmentVendor,
            accessToken: SecretString,
            refreshToken: SecretString?,
            accessTokenExpiresAt: DateTime,
            refreshTokenExpiresAt: DateTime?,
            vendorChannelId: String?,
        ): DbFulfillmentCredentials {
            val existing = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
            ) ?: return create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                accessToken = accessToken,
                refreshToken = refreshToken,
                accessTokenExpiresAt = accessTokenExpiresAt,
                refreshTokenExpiresAt = refreshTokenExpiresAt,
                vendorChannelId = vendorChannelId,
            )

            existing.accessToken = accessToken
            existing.refreshToken = refreshToken
            existing.accessTokenExpiresAt = accessTokenExpiresAt
            existing.refreshTokenExpiresAt = refreshTokenExpiresAt
            existing.vendorChannelId = vendorChannelId
            existing.unlinkedAt = null
            return session.update(existing)
        }
    }
}
