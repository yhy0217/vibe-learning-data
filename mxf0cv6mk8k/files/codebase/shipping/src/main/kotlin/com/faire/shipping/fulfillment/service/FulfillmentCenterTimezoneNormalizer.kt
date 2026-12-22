package com.faire.shipping.fulfillment.service

import com.faire.common.trimToNull
import org.joda.time.DateTimeZone
import com.ibm.icu.util.TimeZone as IcuTimeZone

internal object FulfillmentCenterTimezoneNormalizer {
    fun toIanaOrNull(timezone: String?): String? {
        val trimmed = timezone?.trimToNull() ?: return null
        return try {
            DateTimeZone.forID(trimmed).id
        } catch (_: IllegalArgumentException) {
            val windowsMapped = IcuTimeZone.getIDForWindowsID(trimmed, null) ?: return null
            try {
                DateTimeZone.forID(windowsMapped).id
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
