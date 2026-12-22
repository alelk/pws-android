package io.github.myorg.myapp.features.conventions

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * The path data takes through the UI (compose-multiplatform-ui, `references/data-path.md`): one typed border, one
 * owner, refusals read, time from one place. `UiConventionsTest` checks the shape of files and stays green while this
 * path rots.
 *
 * Each rule counts violations per file and is compared with `src/jvmTest/resources/ratchets/<name>.txt`
 * (`<count> <path>`, `  # reason` for an entry that stays) by exact equality; a missing file is an empty list. On a
 * mismatch the list as it is now is written to `build/ratchets/` — copy it over only if nothing grew.
 */
class UiDataPathRatchetTest :
    FunSpec({
        // Vacuity floor: raise it to just under the real number of sources.
        test("the sources are found") { sources.size shouldBeGreaterThan 0 }

        rules.forEach { rule ->
            test(rule.name) { ratchet(rule.name, sources.associate { it.path to rule.count(it) }) }

            test("${rule.name}: sees a planted violation and passes an innocent source") {
                withClue("planted") { rule.count(rule.planted) shouldBeGreaterThan 0 }
                withClue("innocent") { rule.count(rule.innocent) shouldBe 0 }
            }
        }
    })

// Top-level values initialise in file order: the constants stand above everything that reads them.
private const val SOURCE_ROOT = "src/commonMain/kotlin"
private val BLOCK_COMMENT = Regex("""(?s)/\*.*?\*/""")
private val LINE_COMMENT_OR_IMPORT = Regex("""(?m)(?<!:)//.*$|^import .*$""")

private class Source(
    val path: String,
    text: String,
) {
    /** Without comments and imports. */
    val code = text.replace(BLOCK_COMMENT, "").replace(LINE_COMMENT_OR_IMPORT, "")
    val isComposable = "@Composable" in code

    /** Where a DTO becomes a model. Match your own layout. */
    val isBorder = path.endsWith("Mapping.kt") || "/model/" in path
    val isRoute = path.endsWith("Route.kt") || path.endsWith("Address.kt")
}

private class Rule(
    val name: String,
    val planted: Source,
    val innocent: Source,
    val count: (Source) -> Int,
)

private fun screen(text: String) = Source("x/Screen.kt", text)

private fun border(text: String) = Source("x/ThingMapping.kt", text)

private fun matches(
    pattern: String,
    where: (Source) -> Boolean = { true },
): (Source) -> Int {
    val regex = Regex(pattern)
    return { if (where(it)) regex.findAll(it.code).count() else 0 }
}

private val DTO = Regex("""\b[A-Z]\w*(?:Dto|Response)\b|\.toDto\(\)""")
private val STATE_CLASS = Regex("""\bdata class \w*(?:State|Event)(?:<[^>]*>)?\s*\(""")
private val SEALED_EVENT = Regex("""\bsealed (?:interface|class) \w*Event\b[^{\n]*\{""")

/** A composable file is counted whole; elsewhere only the bodies of state and event classes (a store may map). */
private fun dtoInUi(source: Source): Int {
    val code = source.code
    val bodies =
        if (source.isComposable) {
            listOf(code)
        } else {
            STATE_CLASS.findAll(code).map { code.enclosed(it.range.last, '(', ')') }.toList() +
                SEALED_EVENT.findAll(code).map { code.enclosed(it.range.last, '{', '}') }
        }
    return bodies.sumOf { DTO.findAll(it).count() }
}

/** The text from the bracket at [start] to its pair. */
private fun String.enclosed(
    start: Int,
    open: Char,
    close: Char,
): String {
    var depth = 0
    for (i in start until length) {
        if (this[i] == open) depth++
        if (this[i] == close && --depth == 0) return substring(start, i + 1)
    }
    return substring(start)
}
private val MAPPER = Regex("""\bfun\s+(\w+Dto)\??\.to\w*\(""")

private fun mappedDtos(source: Source) = MAPPER.findAll(source.code).map { it.groupValues[1] }.toList()

private val mappersInTree: Map<String, Int> by lazy { sources.flatMap(::mappedDtos).groupingBy { it }.eachCount() }

/** Every mapper of a DTO that has more than one; a planted sample is counted together with the tree. */
private fun secondMappers(source: Source): Int {
    val own = mappedDtos(source)
    return own.count { dto ->
        val inTree = mappersInTree[dto] ?: 0
        val outside = if (source in sources) 0 else own.count { it == dto }
        inTree + outside > 1
    }
}

private val rules: List<Rule> =
    listOf(
        Rule(
            name = "dto-in-ui",
            planted = screen("data class ThingUiState(val items: List<ThingDto>)"),
            innocent = screen("class ThingStore { fun read(dto: ThingDto) = dto.toModel() }"),
            count = ::dtoInUi,
        ),
        Rule(
            name = "second-mappers",
            planted = screen("fun PlantedDto.toRow() = 1\nfun PlantedDto.toOption() = 2"),
            innocent = border("fun InnocentADto.toModel() = 1\nfun InnocentBDto.toModel() = 2"),
            count = ::secondMappers,
        ),
        Rule(
            name = "string-ids",
            planted = screen("fun open(taskId: String) = Unit"),
            innocent = screen("fun open(taskId: TaskId, valid: String) = Unit"),
            count = matches("""\b(?:\w*[a-z]Id|id)\s*:\s*String\b""") { !it.isBorder && !it.isRoute },
        ),
        Rule(
            name = "parsing-off-border",
            planted = screen("val d = LocalDate.parse(text)"),
            innocent = border("val d = LocalDate.parse(text)"),
            count = matches("""\b(?:LocalDate|LocalTime|LocalDateTime|Instant)(?:\.|::)parse\b""") { !it.isBorder },
        ),
        Rule(
            name = "composables-with-data",
            planted = screen("@Composable\nfun S(api: ThingApi = koinInject()) = Unit"),
            innocent = screen("@Composable\nfun S() { val share = koinInject<ShareSheet>() }"),
            count =
                matches("""koinInject<\w*(?:Store|Api)>|:\s*\w*(?:Store|Api)\??\s*=\s*koinInject\(""") {
                    it.isComposable
                },
        ),
        Rule(
            name = "device-time",
            planted = screen("val now = Clock.System.now()"),
            innocent = Source("x/di/Module.kt", "single<Clock> { Clock.System }"),
            // Exempt DI here; the clock service itself stays in the list, with its count and reason.
            count = matches("""\bClock\.System\b|\bTimeZone\.of\(|\bcurrentSystemDefault\(""") { "/di/" !in it.path },
        ),
        Rule(
            name = "empty-refusal",
            planted = screen("fun f() { api.x().fold({}, { done() }) }"),
            innocent = screen("fun f() { api.x().fold({ show(it) }, {}) }"),
            count = matches("""\.fold\(\s*\{\s*(?:_\s*->\s*)?\}|ifLeft\s*=\s*\{\s*\}|\.onLeft\s*\{\s*\}"""),
        ),
    )

private val sources: List<Source> by lazy {
    File(SOURCE_ROOT)
        .walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .map { Source(it.invariantSeparatorsPath, it.readText()) }
        .toList()
}

private fun ratchet(
    name: String,
    actual: Map<String, Int>,
) {
    val file = File("src/jvmTest/resources/ratchets/$name.txt")
    val lines = if (file.isFile) file.readLines().filter { it.isNotBlank() } else emptyList()
    val known = lines.associate { it.substringBefore("  #").substringAfter(' ') to it.substringBefore(' ').toInt() }
    val reasons =
        lines.filter { "  #" in it }.associate {
            it.substringBefore("  #").substringAfter(' ') to "  #" + it.substringAfter("  #")
        }
    val found = actual.filterValues { it > 0 }.toSortedMap()
    if (found != known.toSortedMap()) {
        val proposed = File("build/ratchets/$name.txt").apply { parentFile.mkdirs() }
        proposed.writeText(found.entries.joinToString("") { (k, n) -> "$n $k${reasons[k].orEmpty()}\n" })
    }
    withClue("ratchet '$name': fix what grew; for what was fixed, copy build/ratchets/$name.txt over $file") {
        found shouldBe known.toSortedMap()
    }
}
