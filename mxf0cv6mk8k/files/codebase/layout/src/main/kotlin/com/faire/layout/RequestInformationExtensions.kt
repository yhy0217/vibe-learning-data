package com.faire.layout

import com.faire.core.session.RequestInformation

internal val RequestInformation.isMobileClient: Boolean
    get() = isWebMobile || isMobileApp
