package com.faire.carts.taxes

import com.faire.proto.shipping.KnownTariffCode
import com.faire.tariff_codes.TariffCodePersister
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsNoopTariffCodePersister @Inject constructor() : TariffCodePersister {
    override fun createOrUpdateTariffCode(tariffCode: String, valid: Boolean, validOverride: Boolean): KnownTariffCode {
        TODO("Not yet implemented")
    }
}
