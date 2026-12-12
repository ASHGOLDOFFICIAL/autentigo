package org.aulune.authentigo
package adapters


import cats.effect.IO
import cats.effect.testing.scalatest.AsyncIOSpec
import org.scalatest.Assertion
import org.scalatest.GivenWhenThen
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers


/** Tests for [[Argon2iPasswordHasher]]. */
final class Argon2iPasswordHasherTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers:

  private def stand(
      testCase: PasswordHasher[IO] => IO[Assertion],
  ): IO[Assertion] = Argon2iPasswordHasher.build[IO].flatMap(testCase)

  private val password = "password"

  behavior of "hashing"

  it should "hash and verify passwords" in stand { service =>
    for
      _ = Given("a password and its freshly generated hash")
      hash <- service.hashPassword(password)
      _ = When("the hasher checks the supplied password and hash")
      valid <- service.verifyPassword(password, hash)
    yield
      Then("accept the password")
      valid shouldBe true
  }

  it should "mark password as invalid when given wrong password" in stand {
    service =>
      for
        _ = Given("a hash generated from a different password")
        hash <- service.hashPassword(password)
        _ = When("the hasher checks the supplied password and hash")
        valid <- service.verifyPassword("wrong_password", hash)
      yield
        Then("mark password as invalid")
        valid shouldBe false
  }

  it should "mark password as invalid when given invalid hash" in stand {
    service =>
      for
        _ = Given("a malformed hash")
        malformedHash = "malformed"
        _ = When("the hasher checks the supplied password and hash")
        valid <- service.verifyPassword(password, malformedHash)
      yield
        Then("mark password as invalid")
        valid shouldBe false
  }
