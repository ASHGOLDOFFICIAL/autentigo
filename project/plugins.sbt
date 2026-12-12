val sbtAssemblyVersion = "2.3.1"
val sbtIdeSettingsVersion = "1.1.2"
val sbtScalafmtVersion = "2.5.5"

addSbtPlugin("com.eed3si9n"        % "sbt-assembly"     % sbtAssemblyVersion)
addSbtPlugin("org.jetbrains.scala" % "sbt-ide-settings" % sbtIdeSettingsVersion)

// https://index.scala-lang.org/scalameta/sbt-scalafmt/artifacts/sbt-scalafmt
addSbtPlugin("org.scalameta" % "sbt-scalafmt" % sbtScalafmtVersion)
