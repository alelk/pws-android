package io.github.myorg.myapp.features.components.approval

import androidx.compose.runtime.Composable
import io.github.myorg.myapp.domain.policy.ApprovalMode
import io.github.myorg.myapp.features.generated.resources.Res
import io.github.myorg.myapp.features.generated.resources.approval_who_full_advisory
import io.github.myorg.myapp.features.generated.resources.approval_who_full_automatic
import io.github.myorg.myapp.features.generated.resources.approval_who_full_manual
import io.github.myorg.myapp.features.generated.resources.approval_who_full_none
import io.github.myorg.myapp.features.generated.resources.approval_who_hint_advisory
import io.github.myorg.myapp.features.generated.resources.approval_who_hint_automatic
import io.github.myorg.myapp.features.generated.resources.approval_who_hint_manual
import io.github.myorg.myapp.features.generated.resources.approval_who_hint_none
import io.github.myorg.myapp.features.generated.resources.approval_who_inherit_group
import io.github.myorg.myapp.features.generated.resources.approval_who_inherit_workspace
import io.github.myorg.myapp.features.generated.resources.approval_who_now
import io.github.myorg.myapp.features.generated.resources.approval_who_short_advisory
import io.github.myorg.myapp.features.generated.resources.approval_who_short_automatic
import io.github.myorg.myapp.features.generated.resources.approval_who_short_manual
import io.github.myorg.myapp.features.generated.resources.approval_who_short_none
import io.github.myorg.myapp.features.generated.resources.approval_who_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The layer an unset mode comes from (resolved item → group → workspace) — what «Same as group» /
 * «Same as workspace» names.
 */
enum class ApprovalLayer { Group, Workspace }

/**
 * «Who approves» — **the one source of the approval mode's words.**
 *
 * Every screen that shows or sets the mode asks here: workspace settings, a group, a recurring item,
 * the item form, quick add, the verdict card. `OneWordPerConceptTest` fails the build if any other
 * file reads an `approval_who_*` key — a second reader is a second place a word can drift.
 *
 * Forms: the full value is the picker's row, the short value is the value of a row that opens the
 * picker, the hint is the picker's second line. An inherited value says where it comes from **and**
 * what it is: «Same as workspace · AI advises» ([rowValue]).
 *
 * The choice of keys is pure (`fullOf`, `rowParts` …) and unit-tested without composition; the
 * `@Composable` functions only resolve strings. Every `when` is exhaustive without `else`: a new mode
 * does not compile until it has words.
 */
@Suppress("TooManyFunctions") // one function per form of the concept: the point is that there is no other place
object ApprovalModeWording {
    /** The picker's order: from the simplest to the most automatic. */
    val ORDER: List<ApprovalMode> =
        listOf(ApprovalMode.None, ApprovalMode.Manual, ApprovalMode.Advisory, ApprovalMode.Automatic)

    val titleResource: StringResource get() = Res.string.approval_who_title

    /** Logic that must agree with the words lives next to them (e.g. which modes need the AI feature). */
    fun needsAi(mode: ApprovalMode): Boolean = mode == ApprovalMode.Advisory || mode == ApprovalMode.Automatic

    internal fun fullOf(mode: ApprovalMode): StringResource =
        when (mode) {
            ApprovalMode.None -> Res.string.approval_who_full_none
            ApprovalMode.Manual -> Res.string.approval_who_full_manual
            ApprovalMode.Advisory -> Res.string.approval_who_full_advisory
            ApprovalMode.Automatic -> Res.string.approval_who_full_automatic
        }

    internal fun shortOf(mode: ApprovalMode): StringResource =
        when (mode) {
            ApprovalMode.None -> Res.string.approval_who_short_none
            ApprovalMode.Manual -> Res.string.approval_who_short_manual
            ApprovalMode.Advisory -> Res.string.approval_who_short_advisory
            ApprovalMode.Automatic -> Res.string.approval_who_short_automatic
        }

    internal fun hintOf(mode: ApprovalMode): StringResource =
        when (mode) {
            ApprovalMode.None -> Res.string.approval_who_hint_none
            ApprovalMode.Manual -> Res.string.approval_who_hint_manual
            ApprovalMode.Advisory -> Res.string.approval_who_hint_advisory
            ApprovalMode.Automatic -> Res.string.approval_who_hint_automatic
        }

    internal fun inheritOf(from: ApprovalLayer): StringResource =
        when (from) {
            ApprovalLayer.Group -> Res.string.approval_who_inherit_group
            ApprovalLayer.Workspace -> Res.string.approval_who_inherit_workspace
        }

    /**
     * The parts of a calling row's value, in order: its own mode alone («AI advises»), or the layer it
     * inherits from and, when known, what that layer says («Same as workspace», «AI advises»).
     */
    internal fun rowParts(
        own: ApprovalMode?,
        inherited: ApprovalMode?,
        from: ApprovalLayer,
    ): List<StringResource> =
        if (own != null) listOf(shortOf(own)) else listOfNotNull(inheritOf(from), inherited?.let(::shortOf))

    @Composable
    fun title(): String = stringResource(Res.string.approval_who_title)

    @Composable
    fun full(mode: ApprovalMode): String = stringResource(fullOf(mode))

    @Composable
    fun short(mode: ApprovalMode): String = stringResource(shortOf(mode))

    @Composable
    fun hint(mode: ApprovalMode): String = stringResource(hintOf(mode))

    @Composable
    fun inherit(from: ApprovalLayer): String = stringResource(inheritOf(from))

    /** «Now: AI advises, a person decides» — under the inheritance row of the picker. */
    @Composable
    fun now(mode: ApprovalMode): String = stringResource(Res.string.approval_who_now, full(mode))

    /** A calling row's value: «Same as workspace · AI advises» when inherited, «AI advises» when its own. */
    @Composable
    fun rowValue(
        own: ApprovalMode?,
        inherited: ApprovalMode?,
        from: ApprovalLayer,
    ): String = rowParts(own, inherited, from).map { stringResource(it) }.joinToString(SEPARATOR)

    /** «Who approves · AI advises, a person decides» — the setting named with its value, on one line. */
    @Composable
    fun labelled(mode: ApprovalMode): String = title() + SEPARATOR + full(mode)

    private const val SEPARATOR = " · "
}
