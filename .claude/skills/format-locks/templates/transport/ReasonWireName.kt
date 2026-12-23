package io.github.myorg.myapp.server.transport

import io.github.myorg.myapp.contract.error.ValidationReasons
import io.github.myorg.myapp.domain.common.error.ValidationReason

/*
 * TEMPLATE. The domain knows a closed enum (it must not import api:contract); the transport turns it into the wire
 * constant by ONE exhaustive `when` - no `else`. A new reason without a wire name does not compile.
 * Domain side: `DomainError.ValidationError(message: String, reason: ValidationReason? = null)`.
 */
internal fun ValidationReason.wireName(): String =
    when (this) {
        ValidationReason.TooManyOpenItems -> ValidationReasons.TOO_MANY_OPEN_ITEMS
    }
