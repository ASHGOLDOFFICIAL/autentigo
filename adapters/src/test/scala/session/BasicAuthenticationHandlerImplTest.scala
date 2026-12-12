package org.aulune.authentigo
package adapters
package session


import domain.token.TotpSecret
import domain.user.Email
import domain.user.User
import domain.user.UserId
import domain.user.UserRepository

import cats.effect.IO
import cats.effect.testing.scalatest.AsyncIOSpec
import cats.syntax.all.given
import org.scalamock.scalatest.AsyncMockFactory
import org.scalatest.Assertion
import org.scalatest.GivenWhenThen
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers


/** Tests for [[BasicAuthenticationHandlerImpl]]. */
final class BasicAuthenticationHandlerImplTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers
    with AsyncMockFactory:

  private val mockRepo = mock[UserRepository[IO]]
  private val mockHasher = mock[PasswordHasher[IO]]

  private def stand(
      testCase: BasicAuthenticationHandler[IO] => IO[Assertion],
  ): IO[Assertion] = testCase(
    BasicAuthenticationHandlerImpl(
      repo = mockRepo,
      hasher = mockHasher,
    ),
  )

  private val user = User.unsafe(
    id = UserId.unsafe("a18432b9-9552-4b95-8e8a-e36dba18c1ac"),
    email = Email.unsafe("user@example.com"),
    hashedPassword = Option("hash"),
    totpSecret = TotpSecret.unsafe("totp_secret"),
  )
  private val password = "password"

  private def mockGetByEmail(returning: IO[Option[User]]) =
    mockRepo.getByEmail.expects(user.email).returning(returning)
  private def mockVerifyPassword(password: String, returning: IO[Boolean]) =
    mockHasher.verifyPassword
      .expects(password, user.hashedPassword.get)
      .returning(returning)

  behavior of "authenticate"

  it should "return user if everything is OK" in stand { service =>
    for
      _ = Given("the email and password match a stored user")
      _ = mockGetByEmail(user.some.pure)
      _ = mockVerifyPassword(password, true.pure)
      _ = When("the handler checks the credentials")
      result <- service.authenticate(user.email, password)
    yield
      Then("return user")
      result shouldBe user.some
  }

  it should "return None if user with given email doesn't exist" in stand {
    service =>
      for
        _ = Given("user with given email doesn't exist")
        _ = mockGetByEmail(None.pure)
        _ = When("the handler checks the credentials")
        result <- service.authenticate(user.email, password)
      yield
        Then("return None")
        result shouldBe None
  }

  it should "return None if password is not valid" in stand { service =>
    for
      _ = Given("password is not valid")
      _ = mockGetByEmail(user.some.pure)
      _ = mockVerifyPassword(password, false.pure)
      _ = When("the handler checks the credentials")
      result <- service.authenticate(user.email, password)
    yield
      Then("return None")
      result shouldBe None
  }
