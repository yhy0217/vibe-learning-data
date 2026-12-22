package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.shipments.FulfillmentRequestEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentOrderShippingDbMigrationConfiguration.FulfillmentOrderTokenedMigratingEntity
import com.faire.shipping.proto.FulfillmentRequest
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.AttributeConverter
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private const val ORDER_TAGS_DELIMITER = ","

@YawnEntity
@Entity
@Table(name = "fulfillment_requests")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentRequest :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_REQUEST>,
    Wireable<FulfillmentRequest>,
    DbShippingMigratingReplicatedEntity<FulfillmentRequestEvent>,
    FulfillmentOrderTokenedMigratingEntity {
    private constructor(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shippingAddressToken: Token<ADDRESS>,
        startFulfillmentAt: DateTime,
        totalOrderValue: FaireMoney,
        fulfillmentVendor: FulfillmentVendor,
        externalOrderId: String?,
        sourceOrderReferenceId: String?,
        recipientName: String?,
        orderTags: List<String>,
        pushStatus: PushStatus,
        fulfillmentStatus: FulfillmentStatus,
        pushedAt: DateTime?,
    ) : super() {
        this.token = Token.generate()
        this.fulfillmentOrderToken = fulfillmentOrderToken
        this.shippingAddressToken = shippingAddressToken
        this.startFulfillmentAt = startFulfillmentAt
        setTotalOrderValue(totalOrderValue.amountCents!!, totalOrderValue.currencyUnit())
        this.fulfillmentVendor = fulfillmentVendor
        this.externalOrderId = externalOrderId
        this.sourceOrderReferenceId = sourceOrderReferenceId
        this.recipientName = recipientName
        this.orderTags = orderTags
        this.pushStatus = pushStatus
        this.fulfillmentStatus = fulfillmentStatus
        this.pushedAt = pushedAt
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_REQUEST>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentRequest>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentRequestEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentRequestEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column
    override lateinit var fulfillmentOrderToken: Token<FULFILLMENT_ORDER>
        protected set

    @Column
    lateinit var shippingAddressToken: Token<ADDRESS>
        protected set

    @Column
    lateinit var startFulfillmentAt: DateTime
        protected set

    @Column
    private var totalOrderValueMinor: Long = 0

    @Column
    lateinit var totalOrderValueCurrency: CurrencyUnit
        protected set

    val totalOrderValue: FaireMoney
        get() = moneyOf(totalOrderValueMinor, totalOrderValueCurrency)

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column
    var externalOrderId: String? = null
        protected set

    @Column
    var sourceOrderReferenceId: String? = null
        protected set

    @Column
    var recipientName: String? = null
        protected set

    @Column(length = 500)
    @Convert(converter = OrderTagsConverter::class)
    var orderTags: List<String> = listOf()
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var pushStatus: PushStatus
        protected set

    @Column
    var pushedAt: DateTime? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentStatus: FulfillmentStatus
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfillment_request_token", referencedColumnName = "token")
    private val fulfillmentRequestItems = mutableListOf<DbFulfillmentRequestItem>()

    fun getFulfillmentRequestItems(): List<DbFulfillmentRequestItem> = fulfillmentRequestItems.toList()

    fun setTotalOrderValue(amountMinor: Long, currency: CurrencyUnit) {
        this.totalOrderValueMinor = amountMinor
        this.totalOrderValueCurrency = currency
    }

    fun markOrderPushed(externalOrderId: String, pushedAt: DateTime) {
        this.externalOrderId = externalOrderId
        this.pushStatus = PushStatus.PUSHED
        this.fulfillmentStatus = FulfillmentStatus.PROCESSING
        if (this.pushedAt == null) {
            this.pushedAt = pushedAt
        }
    }

    fun repointExternalOrderId(externalOrderId: String) {
        this.externalOrderId = externalOrderId
    }

    fun markCanceled() {
        this.pushStatus = PushStatus.CANCELED
    }

    fun markVendorExceptionIfProcessing() {
        if (this.fulfillmentStatus == FulfillmentStatus.PROCESSING) {
            this.fulfillmentStatus = FulfillmentStatus.VENDOR_EXCEPTION
        }
    }

    fun markProcessingIfVendorException() {
        if (this.fulfillmentStatus == FulfillmentStatus.VENDOR_EXCEPTION) {
            this.fulfillmentStatus = FulfillmentStatus.PROCESSING
        }
    }

    override fun toWire(wireAdapter: WireAdapter): FulfillmentRequest {
        return FulfillmentRequest(
            token = token.id,
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            fulfillmentVendor = fulfillmentVendor,
            externalOrderId = externalOrderId,
            sourceOrderReferenceId = sourceOrderReferenceId,
            pushStatus = pushStatus,
            pushedAt = pushedAt?.millis,
            fulfillmentStatus = fulfillmentStatus,
            startFulfillmentAt = startFulfillmentAt.millis,
            totalOrderValue = totalOrderValue,
            items = getFulfillmentRequestItems().map { wireAdapter.toWire(it) },
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            shippingAddressToken = shippingAddressToken.id,
            recipientName = recipientName,
            orderTags = orderTags,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
            shippingAddressToken: Token<ADDRESS>,
            startFulfillmentAt: DateTime,
            totalOrderValue: FaireMoney,
            fulfillmentVendor: FulfillmentVendor,
            externalOrderId: String? = null,
            sourceOrderReferenceId: String? = null,
            recipientName: String? = null,
            orderTags: List<String> = listOf(),
            pushStatus: PushStatus = PushStatus.NOT_PUSHED,
            fulfillmentStatus: FulfillmentStatus = FulfillmentStatus.FULFILLMENT_STATUS_UNKNOWN,
            pushedAt: DateTime? = null,
        ): DbFulfillmentRequest {
            return session.save(
                DbFulfillmentRequest(
                    fulfillmentOrderToken = fulfillmentOrderToken,
                    shippingAddressToken = shippingAddressToken,
                    startFulfillmentAt = startFulfillmentAt,
                    totalOrderValue = totalOrderValue,
                    fulfillmentVendor = fulfillmentVendor,
                    externalOrderId = externalOrderId,
                    sourceOrderReferenceId = sourceOrderReferenceId,
                    recipientName = recipientName,
                    orderTags = orderTags,
                    pushStatus = pushStatus,
                    fulfillmentStatus = fulfillmentStatus,
                    pushedAt = pushedAt,
                ),
            )
        }
    }

    private class OrderTagsConverter : AttributeConverter<List<String>, String> {
        override fun convertToDatabaseColumn(attribute: List<String>?): String? {
            return attribute
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString(ORDER_TAGS_DELIMITER)
        }

        override fun convertToEntityAttribute(dbData: String?): List<String> {
            return dbData
                ?.takeIf { it.isNotBlank() }
                ?.split(ORDER_TAGS_DELIMITER)
                ?: listOf()
        }
    }
}
