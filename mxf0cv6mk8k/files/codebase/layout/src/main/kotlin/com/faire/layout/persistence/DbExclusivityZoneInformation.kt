package com.faire.layout.persistence

import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityZoneInformationEvent
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EXCLUSIVITY)
@Entity
@Table(name = "exclusivity_zone_information")
internal class DbExclusivityZoneInformation internal constructor() :
    DbTimestampedEntity(), DbReplicatedEntity<ExclusivityZoneInformationEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbExclusivityZoneInformation>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var resolution: Long = 0
        protected set

    @Column
    var layers: Long = 0
        protected set

    @Column
    lateinit var h3Index: String

    @Column
    var exclusivityZoneVersion: Int = 1

    override fun sync(event: ExclusivityZoneInformationEvent) {
        sourceVersion = event.version
        resolution = event.resolution
        layers = event.layers
        h3Index = event.h3Index
        exclusivityZoneVersion = event.exclusivityZoneVersion
    }

    override fun initialize(session: WriteSession, event: ExclusivityZoneInformationEvent) {
        this.id = Id.generate()
    }
}
