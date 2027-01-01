package jdksymlink.core

import cats.syntax.all.*
import hedgehog.*
import hedgehog.runner.*
import jdksymlink.core.data.*

import java.nio.file.{Files, Path as NioPath}

/** @author Kevin Lee
  * @since 2026-12-31
  */
object UtilsSpec extends Properties {

  override def tests: List[Test] = List(
    property(
      "extractSdkManJavaVersion should extract the version from <major>[.<minor>[.<patch>[.<additional>]]]-<vendor>",
      testExtractSdkManJavaVersionWithoutBuild
    ),
    example(
      "extractSdkManJavaVersion should return None for a name which is not a SDKMAN! Java version",
      testExtractSdkManJavaVersionInvalid
    ),
    example(
      "names should return only the JDKs of the given major version in the order of the version",
      testNamesWithoutBuild
    ),
    property(
      "extractSdkManJavaVersion should extract the version and keep the name when the name has more components, a variant or a build number",
      testExtractSdkManJavaVersionWithBuild
    ),
    example(
      "extractSdkManJavaVersion should extract the version from the names published by SDKMAN!",
      testExtractSdkManJavaVersionPublished
    ),
    example(
      "extractSdkManJavaVersion should use the minor and patch only when they are numbers",
      testExtractSdkManJavaVersionNonNumeric
    ),
    example(
      "names should return the JDK with a build number for each major version",
      testNamesWithBuild
    ),
    example(
      "names should sort the JDKs when the minor or patch of a JDK is not a number",
      testNamesNonNumeric
    ),
    example(
      "names should sort the JDKs when the patch of a JDK is larger than Int.MaxValue",
      testNamesLargeNumber
    ),
    example(
      "names should sort the JDKs by the additional components and the build number",
      testNamesFullVersion
    ),
  )

  private def genNumber: Gen[String] = Gen.int(Range.linear(0, 999)).map(_.toString)

  private def genVendor: Gen[String] =
    Gen.element1("tem", "zulu", "amzn", "librca", "open", "graalce", "sapmchn", "ms")

  /* Each component can exist only when the previous one exists. */
  private def genVersion: Gen[VerStr] = for {
    major <- Gen.int(Range.linear(1, 99)).map(_.toString)
    minor <- genNumber.option
    patch <- minor.fold(Gen.constant(none[String]))(_ => genNumber.option)
  } yield VerStr.majorMinorPatch(major, minor, patch)

  private def renderVersion(version: VerStr): String =
    (version.major :: version.minor.toList ++ version.patch.toList).mkString(".")

  def testExtractSdkManJavaVersionWithoutBuild: Property = for {
    version    <- genVersion.log("version")
    additional <- version
                    .patch
                    .fold(Gen.constant(none[String]))(_ => genNumber.option)
                    .log("additional")
    vendor     <- genVendor.log("vendor")
  } yield {
    val name = s"${renderVersion(version)}${additional.fold("")("." + _)}-$vendor"
    Utils.extractSdkManJavaVersion(name) ==== Some((name, version.copy(additional = additional.toList)))
  }

  def testExtractSdkManJavaVersionInvalid: Result =
    Result.all(
      List("", "current", "21", "21.0.13", "21.0.13-", "-tem", "21..13-tem", "21.0.13 -tem").map { name =>
        Utils.extractSdkManJavaVersion(name) ==== None
      }
    )

  def testNamesWithoutBuild: Result =
    namesOf(
      21,
      List("21.0.13-tem", "21.0.2-graalce", "17.0.9-graalce", "21-open", "8.0.482.1-sem", "current")
    ) ==== List("21-open", "21.0.2-graalce", "21.0.13-tem")

  def testExtractSdkManJavaVersionWithBuild: Property = for {
    version    <- genVersion.log("version")
    additional <- version
                    .patch
                    .fold(Gen.constant(List.empty[String]))(_ => genNumber.list(Range.linear(0, 3)))
                    .log("additional")
    variant    <- Gen.element1("fx", "crac", "fx-crac").option.log("variant")
    build      <- Gen
                    .choice1(genNumber, genNumber.map(n => s"$n.1"), genNumber.map("ea." + _))
                    .option
                    .log("build")
    vendor     <- genVendor.log("vendor")
  } yield {
    val components = (renderVersion(version) :: additional).mkString(".")
    val name       = s"$components${variant.fold("")("-" + _)}${build.fold("")("+" + _)}-$vendor"
    val expected   = version.copy(
      additional = additional,
      variant = variant.map(VerStr.Variant(_)),
      build = build.map(VerStr.Build(_))
    )
    Utils.extractSdkManJavaVersion(name) ==== Some((name, expected))
  }

  def testExtractSdkManJavaVersionPublished: Result =
    Result.all(
      List(
        ("8.0.504+1-zulu", VerStr("8", "0".some, "504".some, List.empty, none, VerStr.Build("1").some)),
        ("11.0.32.1+1-tem", VerStr("11", "0".some, "32".some, List("1"), none, VerStr.Build("1").some)),
        ("17.0.21.0+9-tem", VerStr("17", "0".some, "21".some, List("0"), none, VerStr.Build("9").some)),
        ("21.0.13.1+2-tem", VerStr("21", "0".some, "13".some, List("1"), none, VerStr.Build("2").some)),
        ("25.0.5.1+2-tem", VerStr("25", "0".some, "5".some, List("1"), none, VerStr.Build("2").some)),
        ("11.0.33.1.1-amzn", VerStr("11", "0".some, "33".some, List("1", "1"), none, none)),
        (
          "17.0.21.0-fx+3.1-zulu",
          VerStr("17", "0".some, "21".some, List("0"), VerStr.Variant("fx").some, VerStr.Build("3.1").some)
        ),
        (
          "17.0.21.1.1-crac+1-zulu",
          VerStr("17", "0".some, "21".some, List("1", "1"), VerStr.Variant("crac").some, VerStr.Build("1").some)
        ),
        ("26.0.2.0-fx-zulu", VerStr("26", "0".some, "2".some, List("0"), VerStr.Variant("fx").some, none)),
        ("28.0.0.0+ea.29-open", VerStr("28", "0".some, "0".some, List("0"), none, VerStr.Build("ea.29").some)),
      ).map {
        case (name, expected) =>
          Utils.extractSdkManJavaVersion(name) ==== Some((name, expected))
      }
    )

  def testExtractSdkManJavaVersionNonNumeric: Result =
    Result.all(
      List(
        ("25.r25-mandrel", VerStr("25", none, none, List("r25"), none, none)),
        ("27.ea.22-open", VerStr("27", none, none, List("ea", "22"), none, none)),
        ("25.0.r25-nik", VerStr("25", "0".some, none, List("r25"), none, none)),
        ("25.0.2.r25-mandrel", VerStr("25", "0".some, "2".some, List("r25"), none, none)),
      ).map {
        case (name, expected) =>
          Utils.extractSdkManJavaVersion(name) ==== Some((name, expected))
      }
    )

  def testNamesWithBuild: Result = {
    val dirNames = List("8.0.504+1-zulu", "11.0.32.1+1-tem", "17.0.21.0+9-tem", "21.0.13.1+2-tem", "25.0.5.1+2-tem")
    Result.all(
      List(8, 11, 17, 21, 25).zip(dirNames).map {
        case (javaMajorVersion, expected) =>
          namesOf(javaMajorVersion, dirNames) ==== List(expected)
      }
    )
  }

  def testNamesNonNumeric: Result =
    namesOf(25, List("25.0.5.1+2-tem", "25.0.2-graalce", "25.r25-mandrel")) ====
      List("25.r25-mandrel", "25.0.2-graalce", "25.0.5.1+2-tem")

  def testNamesLargeNumber: Result =
    namesOf(21, List("21.0.99999999999-tem", "21.0.2147483648-tem", "21.0.2-tem")) ====
      List("21.0.2-tem", "21.0.2147483648-tem", "21.0.99999999999-tem")

  /* `ls` lists 21.0.13.1+10-tem before 21.0.13.1+2-tem, and 21.0.13.10+1-tem before 21.0.13.2+1-tem. */
  def testNamesFullVersion: Result =
    namesOf(21, List("21.0.13.10+1-tem", "21.0.13.2+1-tem", "21.0.13.1+10-tem", "21.0.13.1+2-tem")) ====
      List("21.0.13.1+2-tem", "21.0.13.1+10-tem", "21.0.13.2+1-tem", "21.0.13.10+1-tem")

  private def namesOf(javaMajorVersion: Int, dirNames: List[String]): List[String] =
    withTempDir { dir =>
      dirNames.foreach(name => Files.createDirectory(dir.resolve(name)))
      Utils
        .names(JavaMajorVersion(javaMajorVersion), dir.toFile, Utils.extractSdkManJavaVersion)
        .map { case (name, _) => name }
    }

  private def withTempDir[A](f: NioPath => A): A = {
    val dir = Files.createTempDirectory("jdk-sym-link-test")
    try f(dir)
    finally {
      dir.toFile.listFiles.foreach(file => Files.delete(file.toPath))
      Files.delete(dir)
    }
  }

}
