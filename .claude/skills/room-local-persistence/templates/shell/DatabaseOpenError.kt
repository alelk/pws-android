// domain/common — the typed error the shell branches on. The data module returns `DatabaseOpening`
// (it must not see the domain); DI maps one to the other (see AppGraph.kt).
package io.github.myorg.myapp.domain.common

/**
 * The database did not open. The single opening point returns this instead of throwing; the shell
 * shows the safe-mode screen and offers the data files. Two shapes, two different messages:
 */
sealed interface DatabaseOpenError : DomainError {
    /**
     * The file was written by a NEWER build: `user_version` [fileVersion] > this build's
     * [supportedVersion]. The file is untouched. Message: "this data needs a newer version of the
     * app" — NOT "data corrupted", and never a reinstall suggestion.
     */
    data class NewerVersion(
        val fileVersion: Int,
        val supportedVersion: Int,
    ) : DatabaseOpenError

    /**
     * The file does not open: corrupt, not a database, identity mismatch, or a failed migration
     * (after which the file was restored from the pre-migration snapshot byte for byte).
     * [diagnostic] is for the log and the problem report, never shown as the user's message.
     */
    data class Unreadable(
        val diagnostic: DiagnosticText,
    ) : DatabaseOpenError
}
