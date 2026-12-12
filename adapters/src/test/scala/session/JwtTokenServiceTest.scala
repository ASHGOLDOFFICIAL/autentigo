package org.aulune.authentigo
package adapters
package session


import domain.token.TotpSecret
import domain.user.Email
import domain.user.User
import domain.user.UserId
import cats.effect.IO
import cats.effect.testing.scalatest.AsyncIOSpec
import org.scalatest.GivenWhenThen
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers
import pdi.jwt.JwtAlgorithm
import pdi.jwt.JwtCirce
import tofu.logging.Logging
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import scala.concurrent.duration.*


final class JwtTokenServiceTest
    extends AsyncFlatSpec
    with GivenWhenThen
    with AsyncIOSpec
    with Matchers:
  private given Logging.Make[IO] = Logging.Make.plain[IO]

  val generator = KeyPairGenerator.getInstance("EC")
  generator.initialize(new ECGenParameterSpec("secp256r1"))
  val keys = generator.generateKeyPair()
  val service = new JwtTokenService[IO](
    "issuer",
    keys.getPrivate.asInstanceOf[ECPrivateKey],
    keys.getPublic.asInstanceOf[ECPublicKey],
    5.minutes,
    5.minutes,
  )
  val user = User.unsafe(
    UserId.unsafe("00000000-0000-0000-0000-000000000001"),
    Email.unsafe("user@example.com"),
    None,
    TotpSecret.unsafe("totp_secret"),
  )

  behavior of "ID token issuance"

  it should "sign the ID token with an explicit ID token type" in {
    for
      _ = Given("a user and the issuer's signing key")
      _ = When("the issuer generates an ID token")
      token <- service.generateIdToken(user)
      decoded <- IO.fromTry(
        JwtCirce.decodeAll(token, keys.getPublic, Seq(JwtAlgorithm.ES256)),
      )
    yield
      Then("the verified header identifies the ID token")
      decoded._1.typ shouldBe Some("id_token+jwt")
  }

  behavior of "access token validation"

  it should "accept its own tokens and reject both other token types" in {
    for
      _ = Given("one issuer and the same lifetime for all three token types")
      expected <- service.generateAccessToken(user)
      other <- service.generateRefreshToken(user)
      id <- service.generateIdToken(user)
      _ = When("the access decoder verifies each token")
      accepted <- service.decodeAccessToken(expected)
      wrongPurpose <- service.decodeAccessToken(other)
      identityToken <- service.decodeAccessToken(id)
    yield
      Then("only the access token identifies the user")
      (accepted, wrongPurpose, identityToken) shouldBe (
        Some(user.id),
        None,
        None,
      )
  }

  behavior of "refresh token validation"

  it should "accept its own tokens and reject both other token types" in {
    for
      _ = Given("one issuer and the same lifetime for all three token types")
      expected <- service.generateRefreshToken(user)
      other <- service.generateAccessToken(user)
      id <- service.generateIdToken(user)
      _ = When("the refresh decoder verifies each token")
      accepted <- service.decodeRefreshToken(expected)
      wrongPurpose <- service.decodeRefreshToken(other)
      identityToken <- service.decodeRefreshToken(id)
    yield
      Then("only the refresh token identifies the user")
      (accepted, wrongPurpose, identityToken) shouldBe (
        Some(user.id),
        None,
        None,
      )
  }
