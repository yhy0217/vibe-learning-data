package com.faire.shipping

import com.faire.core.http.FaireApiConfig
import misk.config.Config
import misk.web.WebConfig

data class ShippingAppConfig(
    val web: WebConfig,
    val faire_api: FaireApiConfig,
) : Config
