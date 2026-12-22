package io.github.myorg.myapp.features.conventions

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/*
 * Shared readers for the wording convention tests (jvmTest of the UI module).
 *
 * Gradle runs a module's tests with the module directory as the working directory, so the paths
 * below are module-relative. A wrong directory makes every reader return nothing — which is why
 * every test that uses them starts with a floor (values ≥ N, sources ≥ M).
 */

internal const val RESOURCES_ROOT = "src/commonMain/composeResources"
internal const val SOURCES_ROOT = "src/commonMain/kotlin"

/** The default locale's folder and the folders of the others. Default = the fallback, usually English. */
internal const val DEFAULT_LOCALE = "values"
internal val ALL_LOCALES = listOf("values", "values-ru")

/** One value as the user reads it: a `<string>`, or one `<item>` of a `<plurals>` (same key, several values). */
internal data class ResourceValue(
    val key: String,
    val text: String,
    val inPlurals: Boolean,
) {
    override fun toString(): String = "$key: $text"
}

/**
 * Every value of [locale] — `<string>` and each `<item>` of `<plurals>`. XML comments and key names are prose
 * for developers and are not read. Returns empty when the file is missing (the caller's floor catches it).
 */
internal fun readValues(locale: String): List<ResourceValue> {
    val file = File("$RESOURCES_ROOT/$locale/strings.xml")
    if (!file.isFile) return emptyList()
    val root =
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(file)
            .documentElement
    val values = mutableListOf<ResourceValue>()
    val strings = root.getElementsByTagName("string")
    for (i in 0 until strings.length) {
        val element = strings.item(i) as Element
        values += ResourceValue(element.getAttribute("name"), element.textContent, inPlurals = false)
    }
    val plurals = root.getElementsByTagName("plurals")
    for (i in 0 until plurals.length) {
        val element = plurals.item(i) as Element
        val items = element.getElementsByTagName("item")
        for (j in 0 until items.length) {
            values += ResourceValue(element.getAttribute("name"), items.item(j).textContent, inPlurals = true)
        }
    }
    return values
}

/** Every Kotlin file under [root], by its invariant path, with its text. */
internal fun sources(root: String = SOURCES_ROOT): Map<String, String> =
    File(root)
        .walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.invariantSeparatorsPath to it.readText() }

/**
 * Lines that name a key matching [key] — an import of the generated accessor or a `Res.string.x` read — as
 * (file, 1-based line). Matching the name is enough: the generated accessor has the key's own name.
 */
internal fun readersOf(
    sources: Map<String, String>,
    key: Regex,
): List<Pair<String, Int>> =
    sources.flatMap { (path, text) ->
        text.lines().mapIndexedNotNull { index, line -> if (key.containsMatchIn(line)) path to index + 1 else null }
    }
