package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.CustomLogDetails

fun Map<String, Any>.withLogKeys(): Map<String, Any> = mapKeys { CustomLogDetails.key(it.key) }
