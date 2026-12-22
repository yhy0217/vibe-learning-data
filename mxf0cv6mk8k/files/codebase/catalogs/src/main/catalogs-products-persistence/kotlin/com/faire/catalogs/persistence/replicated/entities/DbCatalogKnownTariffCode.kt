package com.faire.catalogs.persistence.replicated.entities

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.international.KnownTariffCodeEvent
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.KnownTariffCode
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "known_tariff_codes")
class DbCatalogKnownTariffCode : DbReplicatedEntity<KnownTariffCodeEvent>, Wireable<KnownTariffCode> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogKnownTariffCode>
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var tariffCode: String
        protected set

    @Column
    var valid: Boolean = false
        protected set

    @Column
    var validOverride: Boolean = false
        protected set

    override fun sync(event: KnownTariffCodeEvent) {
        tariffCode = event.tariffCode
        valid = event.valid
        validOverride = event.validOverride
    }

    override fun initialize(session: WriteSession, event: KnownTariffCodeEvent) {
        id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): KnownTariffCode {
        return KnownTariffCode(
            tariffCode = tariffCode,
            valid = valid,
            validOverride = validOverride,
        )
    }

    companion object {
        fun createOrUpdate(
            session: WriteSession,
            tariffCode: String,
            valid: Boolean,
            validOverride: Boolean = false,
        ): DbCatalogKnownTariffCode {
            val knownTariffCode = find(session, tariffCode)
                ?: DbCatalogKnownTariffCode().apply {
                    this.id = Id.generate()
                    this.tariffCode = tariffCode
                }
            knownTariffCode.valid = valid
            knownTariffCode.validOverride = validOverride
            session.save(knownTariffCode)
            return knownTariffCode
        }

        private fun find(session: ReadSession, tariffCode: String): DbCatalogKnownTariffCode? {
            return session.createYawnCriteria(DbCatalogKnownTariffCodeTable) { knownTariffCode ->
                addEq(knownTariffCode.tariffCode, tariffCode)
            }.uniqueResult()
        }
    }
}
