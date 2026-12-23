package io.github.myorg.myapp.contract.error

/*
 * TEMPLATE (api:contract, commonMain). Both ends read the same declaration: renaming a code is a compile error on
 * server AND client, not a silent mismatch. The transport writes no literal (ErrorCodeLiteralTest).
 */
object ApiErrorCodes {
    const val BAD_REQUEST: String = "BAD_REQUEST"
    const val UNAUTHORIZED: String = "UNAUTHORIZED"
    const val FORBIDDEN: String = "FORBIDDEN"
    const val NOT_FOUND: String = "NOT_FOUND"
    const val ALREADY_EXISTS: String = "ALREADY_EXISTS"
    const val CONFLICT: String = "CONFLICT"
    const val GONE: String = "GONE"
    const val VALIDATION_ERROR: String = "VALIDATION_ERROR"
    const val LOCKED: String = "LOCKED"
    const val TOO_MANY_REQUESTS: String = "TOO_MANY_REQUESTS"
    const val PAYLOAD_TOO_LARGE: String = "PAYLOAD_TOO_LARGE"
    const val UNSUPPORTED_MEDIA_TYPE: String = "UNSUPPORTED_MEDIA_TYPE"
    const val INSUFFICIENT_STORAGE: String = "INSUFFICIENT_STORAGE"
    const val INTERNAL_ERROR: String = "INTERNAL_ERROR"
}

/**
 * `details.reason`: the machine name of a refusal a screen branches on. `message` stays for the logs.
 * A reason may ride on a code other than VALIDATION_ERROR (FORBIDDEN, CONFLICT, INSUFFICIENT_STORAGE) - say which in
 * the KDoc of the constant, because that is what the client's `when (code)` needs.
 */
object ValidationReasons {
    /** The key in `ApiErrorDto.details` (details are strings only). */
    const val DETAILS_KEY: String = "reason"

    const val TOO_MANY_OPEN_ITEMS: String = "too_many_open_items"

    /** Reason of a `FORBIDDEN` (403): the account has not proved its address. */
    const val EMAIL_UNVERIFIED: String = "email_unverified"

    /** Reason of an `INSUFFICIENT_STORAGE` (507): one reason for tenant quota, member share and server ceiling. */
    const val STORAGE_FULL: String = "storage_full"

    /** Reason of an `UNAUTHORIZED` (401) of a re-authentication ONLY; sign-in and refresh carry none (an oracle). */
    const val INVALID_PASSWORD: String = "invalid_password"

    /** An extra `details` key of a reason: its own named constant, never a literal at the call site. */
    const val CURRENT_KEY: String = "current"
}
