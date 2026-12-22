package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table

@YawnEntity
@Entity
@Immutable
@Table(name = "global_holidays")
internal class DbGlobalHoliday : DbEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbGlobalHoliday>
        protected set

    @Column(updatable = false, nullable = false, length = 3)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @Column(updatable = false, nullable = false)
    lateinit var dateOfHoliday: DateTime
        protected set

    @Column(updatable = false, nullable = false, length = 256)
    lateinit var holidayName: String

    @Column(updatable = false, nullable = false)
    var sourceVersion: Long = 0

    internal object Factory {
        fun create(
            session: WriteSession,
            country: Country,
            date: DateTime,
            holidayName: String,
            version: Long,
        ): DbGlobalHoliday {
            val dbHoliday = session.save(
                DbGlobalHoliday().apply {
                    this.id = Id.generate()
                    this.country = country
                    this.holidayName = holidayName
                    this.dateOfHoliday = date
                    this.sourceVersion = version
                },
            )
            return dbHoliday
        }
    }
}
