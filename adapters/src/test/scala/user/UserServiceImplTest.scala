package org.aulune.authentigo
package adapters
package user


import session.AccessTokenService

import application.user.ConfirmPasswordResetRequest
import application.user.CreateUserRequest
import application.user.RequestPasswordResetRequest
import application.user.UserInfo
import application.user.UserService
import application.user.UserServiceError
import domain.token.TokenString
import domain.token.TotpSecret
import domain.token.VerificationCode
import domain.user.Email
import domain.user.User
import domain.user.UserConstraint
import domain.user.UserId
import domain.user.UserRepository

import cats.effect.IO
import cats.effect.std.UUIDGen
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

import java.util.UUID


/** Tests for [[UserServiceImpl]]. */
final class UserServiceImplTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers
    with AsyncMockFactory:
  private given Logging.Make[IO] = Logging.Make.plain[IO]

  private val mockRepo = mock[UserRepository[IO]]
  private val mockHasher = mock[PasswordHasher[IO]]
  private val mockAccess = mock[AccessTokenService[IO]]
  private val mockCodeService = mock[VerificationCodeService[IO]]
  private val mockEmailSender = mock[EmailSender[IO]]

  private val uuid = UUID.fromString("00000000-0000-0000-0000-000000000001")
  private val userId = UserId(uuid)
  private given UUIDGen[IO] = new UUIDGen[IO]:
    override def randomUUID: IO[UUID] = uuid.pure[IO]

  private def stand(
      testCase: UserService[IO] => IO[Assertion],
  ): IO[Assertion] = testCase(
    UserServiceImpl(
      repo = mockRepo,
      hasher = mockHasher,
      accessTokenService = mockAccess,
      codeService = mockCodeService,
      emailSender = mockEmailSender,
    ),
  )

  private val email = Email.unsafe("user@example.com")
  private val password = "password"
  private val hashed = "hashed_password"
  private val accessToken = TokenString.unsafe("access_token_string")
  private val totpSecret = TotpSecret.unsafe("totp_secret")
  private val newTotpSecret = TotpSecret.unsafe("new_totp_secret")
  private val resetCode = VerificationCode.unsafe("123456")

  private val user = User.unsafe(
    id = userId,
    email = email,
    hashedPassword = None,
    totpSecret = totpSecret,
  )
  private val persistedUser =
    user.update(hashedPassword = hashed.some).toOption.get
  private val userInfo = UserInfo(id = user.id, email = user.email)

  private val createUserRequest =
    CreateUserRequest(email = email, password = password)

  private def mockGenerateSecret(returning: IO[TotpSecret]) =
    (() => mockCodeService.generateSecret).expects().returning(returning)

  private def mockHashPassword(returning: IO[String]) =
    mockHasher.hashPassword.expects(password).returning(returning)

  private def mockPersist(returning: IO[Either[UserConstraint, User]]) =
    mockRepo.persist.expects(persistedUser).returning(returning)

  private def mockGet(returning: IO[Option[User]]) =
    mockRepo.get.expects(userId).returning(returning)

  private def mockGetByEmail(returning: IO[Option[User]]) =
    mockRepo.getByEmail.expects(email).returning(returning)

  private def mockDecodeAccessToken(returning: IO[Option[UserId]]) =
    mockAccess.decodeAccessToken.expects(accessToken).returning(returning)

  private def mockGenerateCode(returning: IO[VerificationCode]) =
    mockCodeService.generateCode.expects(totpSecret).returning(returning)

  private def mockSendEmail(returning: IO[Unit]) = mockEmailSender.send
    .expects(
      user.email,
      PasswordResetEmail.Subject,
      PasswordResetEmail.body(resetCode),
    )
    .returning(returning)

  private def mockVerifyCode(returning: IO[Boolean]) =
    mockCodeService.verifyCode
      .expects(totpSecret, resetCode)
      .returning(returning)

  private def mockUpdatePassword(returning: IO[Boolean]) =
    mockRepo.updatePassword
      .expects(userId, hashed, newTotpSecret, totpSecret)
      .returning(returning)

  behavior of "createUser"

  it should "return created user if everything is OK" in stand { service =>
    for
      _ = Given("a valid registration and an available email")
      _ = mockGenerateSecret(totpSecret.pure)
      _ = mockHashPassword(hashed.pure)
      _ = mockPersist(persistedUser.asRight.pure)
      _ = When("the client registers the user")
      result <- service.createUser(createUserRequest)
    yield
      Then("return created user")
      result shouldBe userInfo.asRight
  }

  it should "return InvalidUser if email is invalid" in stand { service =>
    Given("email is invalid")
    val _ = mockGenerateSecret(totpSecret.pure)
    val request = createUserRequest.copy(email = "a")
    When("the client registers the user")
    val result = service.createUser(request)
    Then("return InvalidUser")
    assertDomainError(result)(UserServiceError.InvalidUser)
  }

  it should "return EmailAlreadyTaken if email is taken" in stand { service =>
    Given("email is taken")
    val _ = mockGenerateSecret(totpSecret.pure)
    val _ = mockHashPassword(hashed.pure)
    val _ = mockPersist(UserConstraint.UniqueEmail.asLeft.pure)
    When("the client registers the user")
    val result = service.createUser(createUserRequest)
    Then("return EmailAlreadyTaken")
    assertDomainError(result)(UserServiceError.EmailAlreadyTaken)
  }

  it should "return UserAlreadyExists on ID collision" in stand { service =>
    Given("ID collision")
    val _ = mockGenerateSecret(totpSecret.pure)
    val _ = mockHashPassword(hashed.pure)
    val _ = mockPersist(UserConstraint.UniqueId.asLeft.pure)
    When("the client registers the user")
    val result = service.createUser(createUserRequest)
    Then("return UserAlreadyExists")
    assertDomainError(result)(UserServiceError.UserAlreadyExists)
  }

  it should "handle exceptions from generateSecret gracefully" in stand {
    service =>
      Given("generateSecret fails")
      val _ = mockGenerateSecret(IO.raiseError(new Throwable()))
      When("the client registers the user")
      val result = service.createUser(createUserRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from hashPassword gracefully" in stand {
    service =>
      Given("hashPassword fails")
      val _ = mockGenerateSecret(totpSecret.pure)
      val _ = mockHashPassword(IO.raiseError(new Throwable()))
      When("the client registers the user")
      val result = service.createUser(createUserRequest)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from persist gracefully" in stand { service =>
    Given("persist fails")
    val _ = mockGenerateSecret(totpSecret.pure)
    val _ = mockHashPassword(hashed.pure)
    val _ = mockPersist(IO.raiseError(new Throwable()))
    When("the client registers the user")
    val result = service.createUser(createUserRequest)
    Then("return an internal error")
    assertInternalError(result)
  }

  behavior of "getUser"

  it should "return user info if everything is OK" in stand { service =>
    for
      _ = Given("the token belongs to the requested user")
      _ = mockDecodeAccessToken(userId.some.pure)
      _ = mockGet(user.some.pure)
      _ = When("the client requests the profile")
      result <- service.getUser(userId.toString, accessToken)
    yield
      Then("return user info")
      result shouldBe userInfo.asRight
  }

  it should "return InvalidUserId if id isn't a valid UUID" in stand {
    service =>
      Given("id isn't a valid UUID")
      When("the client requests the profile")
      val result = service.getUser("not-a-uuid", accessToken)
      Then("return InvalidUserId")
      assertDomainError(result)(UserServiceError.InvalidUserId)
  }

  it should "result in Unauthenticated if token cannot be decoded" in stand {
    service =>
      Given("token cannot be decoded")
      val _ = mockDecodeAccessToken(None.pure)
      When("the client requests the profile")
      val result = service.getUser(userId.toString, accessToken)
      Then("result in Unauthenticated")
      assertErrorStatus(result)(ErrorStatus.Unauthenticated)
  }

  it should "result in PermissionDenied if caller requests another user" in stand {
    service =>
      Given("caller requests another user")
      val otherId = UserId.unsafe("98d69db3-3975-4431-8979-4b39dc9c01f7")
      val _ = mockDecodeAccessToken(otherId.some.pure)
      When("the client requests the profile")
      val result = service.getUser(userId.toString, accessToken)
      Then("result in PermissionDenied")
      assertErrorStatus(result)(ErrorStatus.PermissionDenied)
  }

  it should "result in UserNotFound if user cannot be found" in stand {
    service =>
      Given("user cannot be found")
      val _ = mockDecodeAccessToken(userId.some.pure)
      val _ = mockGet(None.pure)
      When("the client requests the profile")
      val result = service.getUser(userId.toString, accessToken)
      Then("result in UserNotFound")
      assertDomainError(result)(UserServiceError.UserNotFound)
  }

  it should "handle exceptions from decodeAccessToken gracefully" in stand {
    service =>
      Given("decodeAccessToken fails")
      val _ = mockDecodeAccessToken(IO.raiseError(new Throwable()))
      When("the client requests the profile")
      val result = service.getUser(userId.toString, accessToken)
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from repo.get gracefully" in stand { service =>
    Given("repo.get fails")
    val _ = mockDecodeAccessToken(userId.some.pure)
    val _ = mockGet(IO.raiseError(new Throwable()))
    When("the client requests the profile")
    val result = service.getUser(userId.toString, accessToken)
    Then("return an internal error")
    assertInternalError(result)
  }

  behavior of "requestPasswordReset"

  it should "email a code when the address is registered" in stand { service =>
    for
      _ = Given("the address is registered")
      _ = mockGetByEmail(user.some.pure)
      _ = mockGenerateCode(resetCode.pure)
      _ = mockSendEmail(().pure)
      _ = When("the client requests a password reset")
      request = RequestPasswordResetRequest(email)
      result <- service.requestPasswordReset(request)
    yield
      Then("email a code")
      result shouldBe ().asRight
  }

  it should "succeed without emailing anything for an unregistered address" in stand {
    service =>
      for
        _ = Given("an unregistered address")
        _ = mockGetByEmail(None.pure)
        _ = When("the client requests a password reset")
        request = RequestPasswordResetRequest(email)
        result <- service.requestPasswordReset(request)
      yield
        Then("succeed without emailing anything")
        result shouldBe ().asRight
  }

  it should "succeed without a lookup for a malformed address" in stand {
    service =>
      for
        _ = Given("a malformed address")
        badRequest = RequestPasswordResetRequest("not-an-email")
        _ = When("the client requests a password reset")
        result <- service.requestPasswordReset(badRequest)
      yield
        Then("succeed without a lookup")
        result shouldBe ().asRight
  }

  it should "handle exceptions from getByEmail gracefully" in stand { service =>
    Given("getByEmail fails")
    val _ = mockGetByEmail(IO.raiseError(new Throwable()))
    When("the client requests a password reset")
    val result =
      service.requestPasswordReset(RequestPasswordResetRequest(email))
    Then("return an internal error")
    assertInternalError(result)
  }

  it should "handle exceptions from generateCode gracefully" in stand {
    service =>
      Given("generateCode fails")
      val _ = mockGetByEmail(user.some.pure)
      val _ = mockGenerateCode(IO.raiseError(new Throwable()))
      When("the client requests a password reset")
      val result =
        service.requestPasswordReset(RequestPasswordResetRequest(email))
      Then("return an internal error")
      assertInternalError(result)
  }

  it should "handle exceptions from emailSender.send gracefully" in stand {
    service =>
      Given("emailSender.send fails")
      val _ = mockGetByEmail(user.some.pure)
      val _ = mockGenerateCode(resetCode.pure)
      val _ = mockSendEmail(IO.raiseError(new Throwable()))
      When("the client requests a password reset")
      val result =
        service.requestPasswordReset(RequestPasswordResetRequest(email))
      Then("return an internal error")
      assertInternalError(result)
  }

  behavior of "confirmPasswordReset"

  private val request = ConfirmPasswordResetRequest(
    email = email,
    code = resetCode,
    newPassword = password,
  )

  it should "reset the password when the code is valid" in stand { service =>
    for
      _ = Given("the code is valid")
      _ = mockGetByEmail(user.some.pure)
      _ = mockVerifyCode(true.pure)
      _ = mockHashPassword(hashed.pure)
      _ = mockGenerateSecret(newTotpSecret.pure)
      _ = mockUpdatePassword(true.pure)
      _ = When("the client confirms the reset")
      result <- service.confirmPasswordReset(request)
    yield
      Then("reset the password")
      result shouldBe ().asRight
  }

  it should "return InvalidPasswordReset for an unregistered email" in stand {
    service =>
      Given("an unregistered email")
      val _ = mockGetByEmail(None.pure)
      When("the client confirms the reset")
      val result = service.confirmPasswordReset(request)
      Then("return InvalidPasswordReset")
      assertDomainError(result)(UserServiceError.InvalidPasswordReset)
  }

  it should "return InvalidPasswordReset for a malformed email" in stand {
    service =>
      Given("a malformed email")
      When("the client confirms the reset")
      val result =
        service.confirmPasswordReset(request.copy(email = "not-an-email"))
      Then("return InvalidPasswordReset")
      assertDomainError(result)(UserServiceError.InvalidPasswordReset)
  }

  it should "return InvalidPasswordReset for a malformed code" in stand {
    service =>
      Given("a malformed code")
      val _ = mockGetByEmail(user.some.pure)
      When("the client confirms the reset")
      val result = service.confirmPasswordReset(request.copy(code = "abc"))
      Then("return InvalidPasswordReset")
      assertDomainError(result)(UserServiceError.InvalidPasswordReset)
  }

  it should "return InvalidPasswordReset when the code doesn't verify" in stand {
    service =>
      Given("the code doesn't verify")
      val _ = mockGetByEmail(user.some.pure)
      val _ = mockVerifyCode(false.pure)
      When("the client confirms the reset")
      val result = service.confirmPasswordReset(request)
      Then("return InvalidPasswordReset")
      assertDomainError(result)(UserServiceError.InvalidPasswordReset)
  }

  it should "return InvalidPasswordReset when the update loses a race" in stand {
    service =>
      Given("the update loses a race")
      val _ = mockGetByEmail(user.some.pure)
      val _ = mockVerifyCode(true.pure)
      val _ = mockHashPassword(hashed.pure)
      val _ = mockGenerateSecret(newTotpSecret.pure)
      val _ = mockUpdatePassword(false.pure)
      When("the client confirms the reset")
      val result = service.confirmPasswordReset(request)
      Then("return InvalidPasswordReset")
      assertDomainError(result)(UserServiceError.InvalidPasswordReset)
  }

  it should "handle exceptions from verifyCode gracefully" in stand { service =>
    Given("verifyCode fails")
    val _ = mockGetByEmail(user.some.pure)
    val _ = mockVerifyCode(IO.raiseError(new Throwable()))
    When("the client confirms the reset")
    val result = service.confirmPasswordReset(request)
    Then("return an internal error")
    assertInternalError(result)
  }

  it should "handle exceptions from updatePassword gracefully" in stand {
    service =>
      Given("updatePassword fails")
      val _ = mockGetByEmail(user.some.pure)
      val _ = mockVerifyCode(true.pure)
      val _ = mockHashPassword(hashed.pure)
      val _ = mockGenerateSecret(newTotpSecret.pure)
      val _ = mockUpdatePassword(IO.raiseError(new Throwable()))
      When("the client confirms the reset")
      val result = service.confirmPasswordReset(request)
      Then("return an internal error")
      assertInternalError(result)
  }

end UserServiceImplTest
