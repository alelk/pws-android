package io.github.alelk.pws.contentdelivery.install

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

/** A new database must get its built-in books again: the marks of the seeding are kept outside of it. */
class SeededHereTest :
  FunSpec({
    val marks = setOf("Book-1-1.0.book.yaml.gz.enc")

    test("marks without a single built-in book belong to another database: everything is seeded again") {
      seededHere(marks, hasBuiltIn = false).shouldBeEmpty()
    }

    test("pair: with a built-in book there the marks hold") {
      seededHere(marks, hasBuiltIn = true) shouldBe marks
    }
  })
