package io.github.myorg.myapp.server.infra

import arrow.core.Either
import arrow.core.left
import io.github.myorg.myapp.domain.common.AccountId
import io.github.myorg.myapp.domain.common.DomainError
import io.github.myorg.myapp.domain.common.MemberId
import io.github.myorg.myapp.domain.identity.account.AccountRepository
import io.github.myorg.myapp.domain.identity.account.DeleteAccountCommand
import io.github.myorg.myapp.domain.identity.member.EraseDependantCommand
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

/*
 * Step NN.N, hostile re-check B — one test per accepted finding, named by its id, on the real
 * database under the runtime role (RLS on). Where a protection is concerned, two tests: the refused /
 * nothing left, and the not refused / neighbour intact ("pair").
 *
 * Every test was proven red on the code of the close commit: the fix removed by one or two lines,
 * the test run, the failure message copied into the close note, the fix restored. The line
 * "To see it fail" above each test says how.
 *
 * Fixtures (`seedTenantOfEverything`, `markDeleting`, `accountDeletion`, `dependantErasure`,
 * `accountExists`, `asAdmin`, `purgeSeededTenants`) come from the project's BaseRepositoryTest;
 * the seed is the same "a tenant with one of everything" the erasure locks use.
 */

/**
 * Delegates to the real repository and fails the first erase — a failure half-way through a
 * multi-transaction erasure. A retry must find everything it needs (finding B6 shape).
 */
private class FailsFirstErase(
    private val real: AccountRepository = BaseRepositoryTest.accounts,
) : AccountRepository by real {
    var failures = 1

    override suspend fun erase(id: AccountId): Either<DomainError, Unit> =
        if (failures-- > 0) DomainError.InfrastructureError("the store said no", null).left() else real.erase(id)
}

/** Reads what the erasure leaves on the member row, as the schema owner (no RLS in the way). */
private fun memberRow(member: String): Pair<String?, String?> =
    BaseRepositoryTest.asAdmin { conn ->
        conn.prepareStatement("SELECT account_id::text, erased_at::text FROM member WHERE id = ?::uuid").use { st ->
            st.setString(1, member)
            st.executeQuery().use { rs ->
                rs.next()
                rs.getString(1) to rs.getString(2)
            }
        }
    }

class RecheckFindingsTest :
    BaseRepositoryTest({
        afterTest { purgeSeededTenants() }

        // To see it fail: drop the "tenant is deleting → leave a trace only" branch in DeleteAccount
        // → Left (the content function refuses a deleting tenant), the account stays.
        test("NN.N B3: an account in a tenant in its week of deletion is deleted — the trace stays, the account goes") {
            val root = erasureStorageRoot("recheck-b3")
            val tenant = seedTenantOfEverything(root)
            markDeleting(tenant.tenantId)

            accountDeletion(root)(DeleteAccountCommand(AccountId(tenant.adminAccount), FIXTURE_PASSWORD))
                .getOrNull()
                .shouldNotBeNull()

            accountExists(tenant.adminAccount) shouldBe false
            val (account, erasedAt) = memberRow(tenant.admin)
            account shouldBe null
            erasedAt.shouldNotBeNull()
        }

        // The pair: the fix must not change the ordinary path.
        test("NN.N B3 pair: the same account in a living tenant is deleted with its content, as before") {
            val root = erasureStorageRoot("recheck-b3-pair")
            val tenant = seedTenantOfEverything(root)

            accountDeletion(root)(DeleteAccountCommand(AccountId(tenant.adminAccount), FIXTURE_PASSWORD))
                .getOrNull()
                .shouldNotBeNull()

            accountExists(tenant.adminAccount) shouldBe false
            memberRow(tenant.admin).first shouldBe null
        }

        // To see it fail: null `member.account_id` in its own transaction before the account erase
        // (the old order) → the second request finds no account: Expected "<uuid>" but actual was null.
        test("NN.N B6: the erase fails half-way — nothing moved; asking again erases it, the account too") {
            val root = erasureStorageRoot("recheck-b6")
            val tenant = seedTenantOfEverything(root)
            val erasure = dependantErasure(root, FailsFirstErase())
            val command =
                EraseDependantCommand(
                    tenantId = tenant.tenantId,
                    actorId = MemberId(tenant.owner),
                    memberId = MemberId(tenant.dependant),
                    currentPassword = FIXTURE_PASSWORD,
                )

            erasure(command).isLeft() shouldBe true
            // The row still names the account: the retry can find it.
            memberRow(tenant.dependant).first shouldBe tenant.dependantAccount
            accountExists(tenant.dependantAccount) shouldBe true

            erasure(command).getOrNull().shouldNotBeNull()
            accountExists(tenant.dependantAccount) shouldBe false
            memberRow(tenant.dependant).first shouldBe null
        }
    })

/*
 * A finding closed "by design" gets a test too — it pins the observed behaviour so the next re-check
 * reads it as decided (a route test, in the transport module):
 *
 *   test("NN.N B10 (by design, ADR 00xx): pairing revokes the session that presented it; the adult's other session lives") {
 *       val presented = signIn(admin, device = "phone-1")
 *       val other = signIn(admin, device = "phone-2")
 *       client.post(PairDevice(), presented.access).status shouldBe HttpStatusCode.Created
 *       client.refresh(presented.refresh).status shouldBe HttpStatusCode.Unauthorized
 *       client.refresh(other.refresh).status shouldBe HttpStatusCode.OK
 *   }
 */
