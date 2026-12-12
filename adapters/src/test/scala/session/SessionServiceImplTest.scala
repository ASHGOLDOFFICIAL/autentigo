package org.aulune.authentigo
package adapters
package session


import application.session.CreateSessionRequest
import application.session.Session
import application.session.SessionService
import application.session.SessionServiceError
import domain.token.TokenString
import domain.token.TotpSecret
import domain.user.Email
import domain.user.User
import domain.user.UserId
import domain.user.UserRepository

import cats.effect.IO
import cats.effect.testing.scalatest.AsyncIOSpec
import cats.syntax.all.given
import org.aulune.commons.errors.ErrorStatus
import org.aulune.commons.errors.ErrorAssertions.assertDomainError
import org.aulune.commons.errors.ErrorAssertions.assertErrorStatus
import org.aulune.commons.errors.ErrorAssertions.assertInternalError
import org.scalamock.scalatest.AsyncMockFactory
import org.scalatest.Assertion
import org.scalatest.GivenWhenThen
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers
import tofu.logging.Logging


/** Tests for [[SessionServiceImpl]]. */
final class SessionServiceImplTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers
    with AsyncMockFactory:
  private given Logging.Make[IO] = Logging.Make.plain[IO]

  private val mockRepo = mock[UserRepository[IO]]
  private val mockBasic = mock[BasicAuthenticationHandler[IO]]
  private val mockAccess = mock[AccessTokenService[IO]]
  private val mockId = mock[IdTokenService[IO]]
  private val mockRefresh = mock[RefreshTokenService[IO]]

  private def stand(
      testCase: SessionService[IO] => IO[Assertion],
  ): IO[Assertion] = testCase(
    SessionServiceImpl(
      repo = mockRepo,
      basicAuthHandler = mockBasic,
      accessTokenService = mockAccess,
      idTokenService = mockId,
      refreshTokenService = mockRefresh,
    ),
  )

  private val userId = UserId.unsafe("00000000-0000-0000-0000-000000000001")
  private val email = Email.unsafe("user@example.com")
  private val password = "password"
  private val accessToken = TokenString.unsafe("access_token_string")
  private val idToken = TokenString.unsafe("id_token_string")
  private val refreshToken = TokenString.unsafe("refresh_token_string")
  private val newRefreshToken = TokenString.unsafe("new_refresh_token_string")

  private val user = User.unsafe(
    id = userId,
    email = email,
    hashedPassword = None,
    totpSecret = TotpSecret.unsafe("totp_secret"),
  )
  private val session = Session(
    accessToken = accessToken,
    idToken = idToken,
    refreshToken = refreshToken,
  )

  private val basicRequest = CreateSessionRequest.BasicAuthentication(
    email = email,
    password = password,
  )

  private def mockAuthenticate(returning: IO[Option[User]]) =
    mockBasic.authenticate
      .expects(user.email, password)
      .returning(returning)

  private def mockGenerateAccessToken(returning: IO[TokenString]) =
    mockAccess.generateAccessToken.expects(user).returning(returning)

  private def mockGenerateIdToken(returning: IO[TokenString]) =
    mockId.generateIdToken.expects(user).returning(returning)

  private def mockGenerateRefreshToken(returning: IO[TokenString]) =
    mockRefresh.generateRefreshToken.expects(user).returning(returning)

  private def mockDecodeRefreshToken(returning: IO[Option[UserId]]) =
    mockRefresh.decodeRefreshToken
      .expects(refreshToken)
      .returning(returning)

  private def mockGet(returning: IO[Option[User]]) =
    mockRepo.get.expects(userId).returning(returning)

  behavior of "createSession"

  it should "return tokens for user if everything is OK" in stand { service =>
    for
      _ = Given("valid credentials for an existing user")
      _ = mockAuthenticate(user.some.pure)
      _ = mockGenerateAccessToken(accessToken.pure)
      _ = mockGenerateIdToken(idToken.pure)
      _ = mockGenerateRefreshToken(refreshToken.pure)
      _ = When("the client signs in")
      result <- service.createSession(basicRequest)
    yield
      Then("return tokens")
      result shouldBe session.asRight
  }

  it should "return InvalidCredentials if couldn't authenticate" in stand {
    service =>
      Given("couldn't authenticate")
      val _ = mockAuthenticate(None.pure)
      When("the client signs in")
      val result = service.createSession(basicRequest)
      Then("return InvalidCredentials")
      assertDomainError(result)(SessionServiceError.InvalidCredentials)
  }

  it should "handle exceptions from authenticate gracefully" in stand {
    service =>
      Given("authenticate fails")
      val _ = mockAuthenticate(IO.raiseError(new Throwable()))
      When("the client signs in")
      val result = service.createSession(basicRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from generateAccessToken gracefully" in stand {
    service =>
      Given("generateAccessToken fails")
      val _ = mockAuthenticate(user.some.pure)
      val _ = mockGenerateAccessToken(IO.raiseError(new Throwable()))
      When("the client signs in")
      val result = service.createSession(basicRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from generateIdToken gracefully" in stand {
    service =>
      Given("generateIdToken fails")
      val _ = mockAuthenticate(user.some.pure)
      val _ = mockGenerateAccessToken(accessToken.pure)
      val _ = mockGenerateIdToken(IO.raiseError(new Throwable()))
      When("the client signs in")
      val result = service.createSession(basicRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from generateRefreshToken gracefully" in stand {
    service =>
      Given("generateRefreshToken fails")
      val _ = mockAuthenticate(user.some.pure)
      val _ = mockGenerateAccessToken(accessToken.pure)
      val _ = mockGenerateIdToken(idToken.pure)
      val _ = mockGenerateRefreshToken(IO.raiseError(new Throwable()))
      When("the client signs in")
      val result = service.createSession(basicRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  behavior of "refreshSession"

  it should "return new tokens if everything is OK" in stand { service =>
    for
      _ = Given("a valid refresh token for an existing user")
      _ = mockDecodeRefreshToken(userId.some.pure)
      _ = mockGet(user.some.pure)
      _ = mockGenerateAccessToken(accessToken.pure)
      _ = mockGenerateIdToken(idToken.pure)
      _ = mockGenerateRefreshToken(newRefreshToken.pure)
      _ = When("the client refreshes the session")
      result <- service.refreshSession(refreshToken)
    yield
      Then("return new tokens")
      result shouldBe session
        .copy(refreshToken = newRefreshToken)
        .asRight
  }

  it should "result in Unauthenticated if token cannot be decoded" in stand {
    service =>
      Given("token cannot be decoded")
      val _ = mockDecodeRefreshToken(None.pure)
      When("the client refreshes the session")
      val result = service.refreshSession(refreshToken)
      Then("result in Unauthenticated")
      assertErrorStatus(result)(ErrorStatus.Unauthenticated)
  }

  it should "result in Unauthenticated if token owner cannot be found" in stand {
    service =>
      Given("token owner cannot be found")
      val _ = mockDecodeRefreshToken(userId.some.pure)
      val _ = mockGet(None.pure)
      When("the client refreshes the session")
      val result = service.refreshSession(refreshToken)
      Then("result in Unauthenticated")
      assertErrorStatus(result)(ErrorStatus.Unauthenticated)
  }

  it should "handle exceptions from decodeRefreshToken gracefully" in stand {
    service =>
      Given("decodeRefreshToken fails")
      val _ = mockDecodeRefreshToken(IO.raiseError(new Throwable()))
      When("the client refreshes the session")
      val result = service.refreshSession(refreshToken)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from repo.get gracefully" in stand { service =>
    Given("repo.get fails")
    val _ = mockDecodeRefreshToken(userId.some.pure)
    val _ = mockGet(IO.raiseError(new Throwable()))
    When("the client refreshes the session")
    val result = service.refreshSession(refreshToken)
    Then("return an internal error")
    assertInternalError(result)
  }

end SessionServiceImplTest
