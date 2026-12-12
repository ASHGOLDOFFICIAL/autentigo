package org.aulune.authentigo
package adapters
package user


import domain.token.TotpSecret
import domain.user.Email
import domain.user.User
import domain.user.UserConstraint
import domain.user.UserId

import cats.effect.IO
import cats.effect.testing.scalatest.AsyncIOSpec
import org.aulune.commons.testing.PostgresTestContainer
import org.scalatest.GivenWhenThen
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers


/** Tests for [[PostgresUserRepository]]. */
final class PostgresUserRepositoryTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers
    with PostgresTestContainer:

  private def stand = makeStand(PostgresUserRepository.build[IO])

  private val testUser = User.unsafe(
    id = UserId.unsafe("7690e9ab-700d-46ef-9e46-2bcce2d56ae3"),
    email = Email.unsafe("user@example.com"),
    hashedPassword = Option("test_hash"),
    totpSecret = TotpSecret.unsafe("totp_secret"),
  )

  behavior of "get"

  it should "return `None` for non-existent user" in stand { repo =>
    for
      _ = Given("non-existent user")
      notSaved = testUser.id
      _ = When("the repository looks up the user by ID")
      user <- repo.get(notSaved)
    yield
      Then("return `None`")
      user shouldBe None
  }

  it should "retrieve existing users" in stand { repo =>
    for
      _ = Given("a previously persisted user")
      _ <- repo.persist(testUser)
      _ = When("the repository looks up the user by ID")
      user <- repo.get(testUser.id)
    yield
      Then("retrieve existing users")
      user shouldBe Some(testUser)
  }

  behavior of "persist"

  it should "persist a new user" in stand { repo =>
    for
      _ = Given("a user with an unused ID and email")
      _ = When("the repository saves the user")
      result <- repo.persist(testUser)
    yield
      Then("persist a new user")
      result shouldBe Right(testUser)
  }

  it should "return the violated constraint if a user exists" in stand { repo =>
    for
      _ = Given("a stored user with the same ID")
      updatedTestUser = testUser
        .update(email = Email.unsafe("new_user@example.com"))
        .getOrElse(throw new IllegalStateException())
      _ = When("the repository saves the user")
      _ <- repo.persist(testUser)
      result <- repo.persist(updatedTestUser)
    yield
      Then("return the violated constraint")
      result shouldBe Left(UserConstraint.UniqueId)
  }

  it should "return the violated constraint when adding user with taken email" in stand {
    repo =>
      for
        _ = Given("another user with the same email")
        another = testUser
          .update(id = UserId.unsafe("eab28102-2ecd-4ff2-8572-58143fbe920d"))
          .getOrElse(throw new IllegalStateException())
        _ = When("the repository saves the user")
        _ <- repo.persist(testUser)
        result <- repo.persist(another)
      yield
        Then("return the violated constraint")
        result shouldBe Left(UserConstraint.UniqueEmail)
  }

  behavior of "getByEmail"

  it should "return `None` for non-existent user" in stand { repo =>
    for
      _ = Given("non-existent user")
      notSaved = testUser.email
      _ = When("the repository looks up the user by email")
      user <- repo.getByEmail(notSaved)
    yield
      Then("return `None`")
      user shouldBe None
  }

  it should "retrieve existing users" in stand { repo =>
    for
      _ = Given("a previously persisted user")
      _ <- repo.persist(testUser)
      _ = When("the repository looks up the user by email")
      user <- repo.getByEmail(testUser.email)
    yield
      Then("retrieve existing users")
      user shouldBe Some(testUser)
  }

  behavior of "updatePassword"

  it should "update the password and TOTP secret when the expected secret matches" in stand {
    repo =>
      for
        _ = Given("the expected secret matches")
        newSecret = TotpSecret.unsafe("new_totp_secret")
        expectedUser = testUser
          .update(hashedPassword = Some("new_hash"), totpSecret = newSecret)
          .getOrElse(throw new IllegalStateException())
        _ = When("the repository attempts the password update")
        _ <- repo.persist(testUser)
        result <- repo.updatePassword(
          id = testUser.id,
          newHashedPassword = "new_hash",
          newTotpSecret = newSecret,
          expectedTotpSecret = testUser.totpSecret,
        )
        user <- repo.get(testUser.id)
      yield
        Then("update the password and TOTP secret")
        (result, user) shouldBe (true, Some(expectedUser))
  }

  it should "return `false` when the expected secret doesn't match" in stand {
    repo =>
      for
        _ = Given("the expected secret doesn't match")
        _ = When("the repository attempts the password update")
        _ <- repo.persist(testUser)
        result <- repo.updatePassword(
          id = testUser.id,
          newHashedPassword = "new_hash",
          newTotpSecret = TotpSecret.unsafe("new_totp_secret"),
          expectedTotpSecret = TotpSecret.unsafe("wrong_secret"),
        )
        user <- repo.get(testUser.id)
      yield
        Then("return `false`")
        (result, user) shouldBe (false, Some(testUser))
  }

  it should "return `false` for a non-existent user" in stand { repo =>
    for
      _ = Given("a non-existent user")
      notSaved = testUser.id
      _ = When("the repository attempts the password update")
      result <- repo.updatePassword(
        id = notSaved,
        newHashedPassword = "new_hash",
        newTotpSecret = TotpSecret.unsafe("new_totp_secret"),
        expectedTotpSecret = testUser.totpSecret,
      )
    yield
      Then("return `false`")
      result shouldBe false
  }

end PostgresUserRepositoryTest
