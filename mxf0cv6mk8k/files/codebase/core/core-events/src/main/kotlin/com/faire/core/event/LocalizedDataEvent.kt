package com.faire.core.event

import com.faire.common.Token
import com.faire.localization.LocaleKey

interface LocalizedDataEvent<T> : VersionedEntityEvent {
    val localeKey: LocaleKey
    val parentToken: Token<T>
}
