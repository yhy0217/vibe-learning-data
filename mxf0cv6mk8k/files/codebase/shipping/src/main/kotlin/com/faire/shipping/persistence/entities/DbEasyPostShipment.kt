package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.EASY_POST_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShipmentVendorFacadeMapper
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostAccount
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipments.EasyPostShipmentEvent
import com.faire.shipments.backend_views.EasyPostFormList
import com.faire.shipments.backend_views.EasyPostFormResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "easy_post_shipments")
@Table(name = "easy_post_shipments")
@TagProductArea(ProductArea.SHIPPING)
class DbEasyPostShipment :
    DbTimestampedEntity,
    SerializableForHibernateBugHHH7668,
    UnkeyedShipmentMigratingEntity,
    ChildEntity {
    private constructor(
        shipmentId: String,
        parcel: EasyPostParcel?,
        forms: EasyPostFormList?,
        customsInfo: EasyPostCustomsInfo?,
        orderId: String?,
        account: EasyPostAccount,
    ) : super() {
        this.id = Id.generate()
        this.shipmentId = shipmentId
        this.token = Token.generate()
        this.parcel = parcel
        this.forms = forms
        this.customsInfo = customsInfo
        this.orderId = orderId
        this.account = account
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbEasyPostShipment>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var token: Token<EASY_POST_SHIPMENT>? = null
        internal set

    /**
     * EasyPost's own identifier for this shipment (`shp_...`), as returned by their API. Despite the
     * name this is not an id on the `shipments` table, and not this row's own id — it is the vendor
     * key that `shipments.easy_post_shipment_id` holds a copy of.
     */
    @Column(unique = true, nullable = false)
    lateinit var shipmentId: String
        protected set

    @Column
    @SerializeAsJson
    var parcel: EasyPostParcel? = null

    @Column
    @SerializeAsJson
    protected var forms: EasyPostFormList? = null

    @Column
    @SerializeAsJson
    var customsInfo: EasyPostCustomsInfo? = null

    @Column
    var orderId: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var account: EasyPostAccount = EasyPostAccount.FAIRE

    @Column
    @Enumerated(EnumType.STRING)
    var refundStatus: EasyPostShipment.RefundStatus? = null

    fun getEasyPostForms(): List<EasyPostForm> = EasyPostFormResolver.resolveEasyPostForms(forms, customsInfo)

    override fun getParentEntities(session: ReadSession): List<DbEntity> =
        session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
            addEq(shipments.easyPostShipmentId, shipmentId)
        }.list()

    fun toEvent(): EasyPostShipmentEvent = EasyPostShipmentEvent(
        shipmentId = shipmentId,
        version = version,
        parcel = parcel,
        forms = forms?.forms ?: listOf(),
        customsInfo = customsInfo,
        orderId = orderId,
        account = account,
        refundStatus = refundStatus,
    )

    @Singleton
    class Factory @Inject internal constructor() {
        fun createOrUpdate(
            session: WriteSession,
            shipment: Shipment,
        ): DbEasyPostShipment {
            val existing = session.createYawnCriteria(DbEasyPostShipmentTable) { shipments ->
                addEq(shipments.shipmentId, shipment.easyPostShipmentId!!)
            }.uniqueResult()
            val parcel = ShipmentVendorFacadeMapper.resolvedEasyPostParcel(shipment)
            val forms = ShipmentVendorFacadeMapper.resolvedEasyPostForms(shipment)
            val formList = if (forms.isNotEmpty()) {
                EasyPostFormList(forms)
            } else {
                null
            }
            val customsInfo = ShipmentVendorFacadeMapper.resolvedEasyPostCustomsInfo(shipment)
            val orderId = shipment.easyPostOrderId
            val account = ShipmentVendorFacadeMapper.resolvedEasyPostAccount(shipment) ?: EasyPostAccount.FAIRE
            return if (existing == null) {
                session.save(
                    DbEasyPostShipment(
                        shipmentId = shipment.easyPostShipmentId!!,
                        parcel = parcel,
                        forms = formList,
                        customsInfo = customsInfo,
                        orderId = orderId,
                        account = account,
                    ),
                )
            } else {
                existing.parcel = parcel
                existing.forms = formList
                existing.customsInfo = customsInfo
                existing.orderId = orderId
                existing.account = account
                session.save(existing)
            }
        }

        fun createOrUpdate(
            session: WriteSession,
            shipment: EasyPostShipment,
        ): DbEasyPostShipment {
            val existing = session.createYawnCriteria(DbEasyPostShipmentTable) { shipments ->
                addEq(shipments.shipmentId, shipment.id!!)
            }.uniqueResult()
            val formList = if (shipment.forms.isNotEmpty()) {
                EasyPostFormList(shipment.forms)
            } else {
                null
            }
            val account = shipment.account ?: EasyPostAccount.FAIRE
            return if (existing == null) {
                session.save(
                    DbEasyPostShipment(
                        shipmentId = shipment.id!!,
                        parcel = shipment.parcel,
                        forms = formList,
                        customsInfo = shipment.customs_info,
                        orderId = shipment.order_id,
                        account = account,
                    ),
                )
            } else {
                existing.parcel = shipment.parcel
                existing.forms = formList
                existing.customsInfo = shipment.customs_info
                existing.orderId = shipment.order_id
                existing.account = account
                session.save(existing)
            }
        }
    }
}
