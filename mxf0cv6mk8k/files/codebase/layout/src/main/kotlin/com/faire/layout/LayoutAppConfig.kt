package com.faire.layout

import com.faire.core.http.FaireApiConfig
import misk.config.Config
import misk.web.WebConfig

data class LayoutAppConfig(
    val web: WebConfig,
    val faire_api: FaireApiConfig,
) : Config
