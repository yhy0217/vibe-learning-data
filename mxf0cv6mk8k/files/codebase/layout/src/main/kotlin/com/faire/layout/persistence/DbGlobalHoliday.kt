package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.core.event.DbReplicatedEntity
import com.faire.events.GlobalHolidayEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * Layout's replica of a public holiday, keyed by country and date.
 *
 * Keyed on (country, date) rather than carrying the source's surrogate id, matching how carts replicates the same
 * table: the source treats that pair as the natural key, and the only reader groups by it.
 */
@YawnEntity
@Entity
@Immutable
@Table(name = "global_holidays")
internal class DbGlobalHoliday :
    DbReplicatedEntity<GlobalHolidayEvent>,
    DbCompositeKeyEntity<DbGlobalHoliday.GlobalHolidayId, DbGlobalHoliday> {
    @Embeddable
    internal data class GlobalHolidayId(
        @Column(updatable = false, nullable = false, length = 3)
        @Enumerated(EnumType.STRING)
        var country: Country,

        @Column(nullable = false, updatable = false)
        var dateOfHoliday: DateTime,
    ) : CompositeId<DbGlobalHoliday> {
        override val id: Id<DbGlobalHoliday>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: GlobalHolidayId
        protected set

    @Transient // Source entity is immutable
    override var sourceVersion: Long = 0L

    @Column(updatable = false, nullable = false, length = 256)
    lateinit var holidayName: String
        protected set

    override fun sync(event: GlobalHolidayEvent) {
        sourceVersion = event.version
        holidayName = event.holidayName
    }

    override fun initialize(session: WriteSession, event: GlobalHolidayEvent) {
        cid = GlobalHolidayId(
            country = event.country,
            dateOfHoliday = event.date,
        )
    }
}
