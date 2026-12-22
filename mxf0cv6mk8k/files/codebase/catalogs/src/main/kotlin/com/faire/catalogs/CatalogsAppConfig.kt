package com.faire.catalogs

import com.faire.core.http.FaireApiConfig
import misk.config.Config
import misk.web.WebConfig

data class CatalogsAppConfig(
    val web: WebConfig,
    val faire_api: FaireApiConfig,
) : Config
