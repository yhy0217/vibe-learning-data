package com.faire.layout.persistence

import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Address
import com.faire.yawn.project.YawnProjection

internal object AddressQueries : EntityWithTokenQueries<DbAddress, ADDRESS>(DbAddress::class.java) {
    fun findAddressProtoOrNull(session: ReadSession, addressToken: Token<ADDRESS>?): Address? {
        return addressToken?.let { findByTokenOrNull(session, it)?.toAddressProto() }
    }

    /**
     * Addresses that have not replicated are absent from the map; addresses that replicated without coordinates map
     * to a [LatLong] whose fields are null.
     */
    fun findLatLongsByTokens(
        session: ReadSession,
        addressTokens: Set<Token<ADDRESS>>,
    ): Map<Token<ADDRESS>, LatLong> {
        if (addressTokens.isEmpty()) return mapOf()

        return addressTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbAddressTable) { addresses ->
                addIn(addresses.token, chunk)
                project(
                    AddressQueries_AddressLatLongProjection.create(
                        token = addresses.token,
                        latitude = addresses.latitude,
                        longitude = addresses.longitude,
                    ),
                )
            }.list()
        }.associate { it.token to LatLong(latitude = it.latitude, longitude = it.longitude) }
    }

    @YawnProjection
    data class AddressLatLong(
        val token: Token<ADDRESS>,
        val latitude: Double?,
        val longitude: Double?,
    )
}
