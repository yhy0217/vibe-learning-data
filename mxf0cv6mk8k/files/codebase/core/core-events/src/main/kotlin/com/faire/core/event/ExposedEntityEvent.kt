package com.faire.core.event

import com.faire.common.TokenType
import com.faire.common.Tokenized

/** An event that represents a [com.faire.persistence.DbExposedEntity] via its [Tokenized]. */
interface ExposedEntityEvent<T : TokenType> : Tokenized<T>
