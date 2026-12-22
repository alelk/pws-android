package io.github.myorg.myapp.server.infra

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe

/*
 * TEMPLATE — the shape of a stage x.1 lock spec (here: stage 12.1, the mine "a member's words outlive
 * the member's erasure", switched on by 12.4). What it shows:
 *
 *  - a GUARD, green today: pins the baseline and the floors against an empty walk;
 *  - a DEMANDING LOCK, red today by meaning, parked as `xtest` with `[PENDING(12.4)]` in the name and
 *    `// PENDING(12.4)` above — `grep -rn "PENDING(12\." server` lists every waiting test;
 *  - its NEIGHBOUR and SKELETON pairs (an absence lock that deletes too much is still green);
 *  - the future class read BY NAME, so the spec compiles before stage 12.3 creates it;
 *  - one SEAM function the building stage rewrites; nothing else in the spec changes when it is switched on.
 *
 * `seedTenantOfEverything`, `seedWordsWithBeacon` (fixture resource with `{{beacon}}` in every personal
 * text column), `textColumnsOfCatalogue`, `asSuperuser`, `countAsSuperuser` are your project's test support.
 */

/** Floors from the inventory (stage 12.0 counted 18 rows in 10 tables): set below, never at, today's numbers. */
private const val MIN_BEACON_ROWS = 12L
private const val MIN_BEACON_TABLES = 8

/** Read by name: stage 12.3 creates it. Before that the lock is red with ClassNotFoundException. */
private const val ERASE_USE_CASE = "io.github.myorg.myapp.domain.identity.member.EraseMember"

/**
 * The seam. TODAY: the nearest thing the product does to a leaving member (switch them off), so the
 * demanding lock is red on its claim, not on a compile error. STAGE 12.4 replaces the body with the real
 * use-case over the real storage; the assertions below are not edited (an edit is a plan correction).
 */
private fun eraseMemberNow(fixture: Fixture): Result<Unit> =
    runCatching {
        Class.forName(ERASE_USE_CASE) // fails until 12.3; remove this line in 12.4 with the body
        asSuperuser { sql("UPDATE member SET status = 'Deactivated' WHERE id = '${fixture.member}'") }
    }

/**
 * Where the beacon is: `table.column -> rows`, zeros dropped, counted as the SUPERUSER over every text,
 * varchar, json, jsonb and array column of the catalogue — RLS would hide exactly what stayed.
 */
private fun beaconCensus(beacon: String): Map<String, Long> =
    textColumnsOfCatalogue()
        .associateWith { column -> countAsSuperuser(column, likePattern = "%$beacon%") }
        .filterValues { it > 0 }

class MemberErasureLocksTest :
    FunSpec({
        test("12.1 lock 1 guard: the beacons are found before — at least 12 rows in 8 tables, each member") {
            val fixture = seedTenantOfEverything().also { seedWordsWithBeacon(it) }
            listOf(fixture.memberBeacon, fixture.siblingBeacon).forEach { beacon ->
                val before = beaconCensus(beacon)
                println("12.1 lock 1: beacon=$beacon rows=${before.values.sum()} columns=${before.size}")
                withClue("before the erasure: $before") {
                    before.values.sum() shouldBeGreaterThanOrEqual MIN_BEACON_ROWS
                    (before.keys.map { it.substringBefore('.') }.toSet().size >= MIN_BEACON_TABLES) shouldBe true
                }
            }
        }

        // PENDING(12.4)
        xtest("12.1 lock 1 [PENDING(12.4)]: after the erasure the beacon is in no text or json column") {
            val fixture = seedTenantOfEverything().also { seedWordsWithBeacon(it) }
            eraseMemberNow(fixture).getOrThrow()
            withClue("left after the erasure") { beaconCensus(fixture.memberBeacon).shouldBeEmpty() }
        }

        // PENDING(12.4)
        xtest("12.1 lock 1 neighbour [PENDING(12.4)]: the sibling's words are where they were") {
            val fixture = seedTenantOfEverything().also { seedWordsWithBeacon(it) }
            val before = beaconCensus(fixture.siblingBeacon)
            eraseMemberNow(fixture).getOrThrow()
            beaconCensus(fixture.siblingBeacon) shouldBe before
        }

        // PENDING(12.4)
        xtest("12.1 lock 1 skeleton [PENDING(12.4)]: facts that stay — same counts before and after") {
            val fixture = seedTenantOfEverything().also { seedWordsWithBeacon(it) }
            val before = skeletonOf(fixture.member)
            eraseMemberNow(fixture).getOrThrow()
            skeletonOf(fixture.member) shouldBe before
        }
    })

/**
 * What must stay when the member's words go (ledger rows, decisions on their submissions, replies whose text is blanked).
 * One query per table; the lock compares the whole map.
 *
 * Red proofs (one line each in the 12.1 notes, the rest in 12.4):
 *  - today, scaffold-free: lock 1 → "ClassNotFoundException: …EraseMember"; second run with the
 *    `Class.forName` line removed: "left after the erasure: {llm_call.request=3, summary.content=1, …}";
 *  - 12.4, broken implementation: drop one column from the erasure's list → lock 1 red naming that column;
 *    erase by tenant instead of member → neighbour red; delete the member's rows instead of blanking → skeleton red.
 */
private fun skeletonOf(member: String): Map<String, Long> =
    mapOf(
        "ledger_entry" to "SELECT count(*) FROM ledger_entry e JOIN wallet w ON w.id = e.wallet_id WHERE w.member_id = ?::uuid",
        "decision" to "SELECT count(*) FROM decision d JOIN submission s ON s.id = d.submission_id WHERE s.author_id = ?::uuid",
        "message" to "SELECT count(*) FROM message WHERE author_member_id = ?::uuid",
    ).mapValues { (_, query) -> countAsSuperuser(query, member) }
