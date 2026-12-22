package com.faire.carts

import com.faire.core.http.FaireApiConfig
import misk.config.Config
import misk.web.WebConfig

internal data class CartsAppConfig(
    val web: WebConfig,
    val faire_api: FaireApiConfig,
) : Config
