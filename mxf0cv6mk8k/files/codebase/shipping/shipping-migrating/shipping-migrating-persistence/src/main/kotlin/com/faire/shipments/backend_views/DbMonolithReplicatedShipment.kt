package com.faire.shipments.backend_views

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializeAsJson
import com.faire.proto.easypost.EasyPostTracker
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table

@TagProductArea(ProductArea.SHIPPING)
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "shipping_monolith_replicated_shipments")
@Table(name = "shipments")
class DbMonolithReplicatedShipment internal constructor() :
    DbShipmentReplicatedView() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbMonolithReplicatedShipment>

    @Column
    @SerializeAsJson
    override var easyPostTracker: EasyPostTracker? = null
        protected set
}
