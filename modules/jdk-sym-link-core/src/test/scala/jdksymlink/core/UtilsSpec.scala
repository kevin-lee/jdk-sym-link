package jdksymlink.core

import cats.syntax.all.*
import hedgehog.*
import hedgehog.runner.*
import jdksymlink.core.data.*

import java.nio.file.{Files, Path as NioPath}
import scala.jdk.CollectionConverters.*
import scala.util.Using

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
    example(
      "extractVersion should extract the version from the JDK names with up to 3 version components",
      testExtractVersion
    ),
    example(
      "extractVersion should return None for a name which is not a supported JDK name",
      testExtractVersionInvalid
    ),
    property(
      "extractVersion should extract every version component from <name>-<version>[-<suffix>].jdk",
      testExtractVersionAdditional
    ),
    property(
      "parseReleaseVersion should parse <major>[.<minor>[.<patch>[.<additional>]*]]",
      testParseReleaseVersion
    ),
    example(
      "parseReleaseVersion should parse the version of Java 8 and before, and ignore the text after the version",
      testParseReleaseVersionExamples
    ),
    example(
      "parseReleaseVersion should return None for a text which is not a version",
      testParseReleaseVersionInvalid
    ),
    example(
      "extractJdkVersion should use the version in the release file for any folder name",
      testExtractJdkVersionRelease
    ),
    example(
      "extractJdkVersion should use the folder name when the release file gives no version",
      testExtractJdkVersionFallback
    ),
    example(
      "extractJdkVersion should ignore a JRE and a folder without a version",
      testExtractJdkVersionNotJdk
    ),
    example(
      "extractJdkVersion should ignore a symbolic link unless its name ends with .jdk",
      testExtractJdkVersionSymLink
    ),
    example(
      "names with extractJdkVersion should list the JDKs of every vendor in the order of the real version",
      testNamesJdk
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

  def testExtractVersion: Result =
    Result.all(
      List(
        ("jdk1.8.0_202.jdk", VerStr.majorMinorPatch("8", "0".some, "202".some)),
        ("adoptopenjdk-8.jdk", VerStr.majorMinorPatch("8", none, none)),
        ("jdk-11.jdk", VerStr.majorMinorPatch("11", none, none)),
        ("temurin-17.jdk", VerStr.majorMinorPatch("17", none, none)),
        ("jdk-11.0.jdk", VerStr.majorMinorPatch("11", "0".some, none)),
        ("jdk-11.0.16.jdk", VerStr.majorMinorPatch("11", "0".some, "16".some)),
        ("jdk-11.0.16-foo.jdk", VerStr.majorMinorPatch("11", "0".some, "16".some)),
      ).map { case (name, expected) => Utils.extractVersion(name) ==== Some((name, expected)) }
    )

  def testExtractVersionInvalid: Result =
    Result.all(
      List("", "jdk17", "openjdk.jdk", "jdk-11.0.16", "zulu-8.jre", "jdk-11..1.jdk", "jdk-11.0.16.1.jdk.jdk").map {
        name => Utils.extractVersion(name) ==== None
      }
    )

  private def genVersionWithAdditional: Gen[VerStr] = for {
    version    <- genVersion
    additional <- version
                    .patch
                    .fold(Gen.constant(List.empty[String]))(_ => genNumber.list(Range.linear(0, 3)))
  } yield version.copy(additional = additional)

  private def renderComponents(version: VerStr): String =
    (renderVersion(version) :: version.additional).mkString(".")

  def testExtractVersionAdditional: Property = for {
    version <- genVersionWithAdditional.log("version")
    vendor  <- Gen.element1("jdk", "sapmachine", "temurin", "zulu").log("vendor")
    suffix  <- Gen.element1("foo", "full").option.log("suffix")
  } yield {
    val name = s"$vendor-${renderComponents(version)}${suffix.fold("")("-" + _)}.jdk"
    Utils.extractVersion(name) ==== Some((name, version))
  }

  /* 1.<n> is the old form of Java <n>, which testParseReleaseVersionExamples tests. */
  def testParseReleaseVersion: Property = for {
    version <- genVersionWithAdditional.map(v => if (v.major === "1") v.copy(major = "9") else v).log("version")
  } yield Utils.parseReleaseVersion(renderComponents(version)) ==== Some(version)

  def testParseReleaseVersionExamples: Result =
    Result.all(
      List(
        ("1.8.0_292", VerStr.majorMinorPatch("8", "0".some, "292".some)),
        ("1.8.0", VerStr.majorMinorPatch("8", "0".some, none)),
        ("1.8.0_345-beta", VerStr.majorMinorPatch("8", "0".some, "345".some)),
        ("11.0.16.1", VerStr("11", "0".some, "16".some, List("1"), none, none)),
        ("27-ea", VerStr.majorMinorPatch("27", none, none)),
      ).map { case (text, expected) => Utils.parseReleaseVersion(text) ==== Some(expected) }
    )

  def testParseReleaseVersionInvalid: Result =
    Result.all(
      List("", "unknown", "17.", "17..1", "-17", "1.8.0_").map { text =>
        Utils.parseReleaseVersion(text) ==== None
      }
    )

  private val version110161 = VerStr("11", "0".some, "16".some, List("1"), none, none)

  def testExtractJdkVersionRelease: Result =
    withTempDir { dir =>
      Result.all(
        List(
          ("amazon-corretto-11.jdk", "JAVA_VERSION=\"11.0.16.1\"", version110161),
          ("jdk.jdk", "IMPLEMENTOR=\"Foo\"\nJAVA_VERSION=\"11.0.16.1\"\nOS_NAME=\"Darwin\"", version110161),
          ("graalvm-ce-java11-22.3.1", "JAVA_VERSION=11.0.16.1", version110161),
          ("jdk-1.8.jdk", "JAVA_VERSION=\"1.8.0_381\"", VerStr.majorMinorPatch("8", "0".some, "381".some)),
          ("temurin-11.jdk", "JAVA_VERSION=\"11.0.16.1\"", version110161),
        ).map {
          case (name, release, expected) =>
            createJdk(dir, name, release)
            Utils.extractJdkVersion(dir.toFile)(name) ==== Some((name, expected))
        }
      )
    }

  def testExtractJdkVersionFallback: Result =
    withTempDir { dir =>
      val name              = "jdk-11.0.16.1.jdk"
      val expected          = Some((name, version110161))
      Files.createDirectory(dir.resolve(name))
      val withoutRelease    = Utils.extractJdkVersion(dir.toFile)(name)
      val withBadRelease    = List("", "JAVA_VERSION=\"unknown\"", "JAVA_VERSION_DATE=\"2022-08-12\"").map { release =>
        createJdk(dir, name, release)
        Utils.extractJdkVersion(dir.toFile)(name) ==== expected
      }
      /* This is not valid UTF-8. */
      Files.write(releaseFile(dir, name), Array[Byte](-1, -2, -1))
      val withBinaryRelease = Utils.extractJdkVersion(dir.toFile)(name)
      Result.all((withoutRelease ==== expected) :: (withBinaryRelease ==== expected) :: withBadRelease)
    }

  def testExtractJdkVersionNotJdk: Result =
    withTempDir { dir =>
      createJdk(dir, "zulu-8.jre", "JAVA_VERSION=\"1.8.0_292\"")
      Files.createDirectory(dir.resolve("something"))
      Result.all(
        List("zulu-8.jre", "something").map(name => Utils.extractJdkVersion(dir.toFile)(name) ==== None)
      )
    }

  /* slink creates links such as jdk11 in the same folder. If it lists them, it can create a link to itself. */
  def testExtractJdkVersionSymLink: Result =
    withTempDir { dir =>
      createJdk(dir, "temurin-11.jdk", "JAVA_VERSION=\"11.0.16.1\"")
      List("jdk11", "openjdk.jdk").foreach { link =>
        Files.createSymbolicLink(dir.resolve(link), dir.resolve("temurin-11.jdk"))
      }
      Result.all(
        List(
          Utils.extractJdkVersion(dir.toFile)("jdk11") ==== None,
          Utils.extractJdkVersion(dir.toFile)("openjdk.jdk") ==== Some(("openjdk.jdk", version110161)),
        )
      )
    }

  def testNamesJdk: Result =
    withTempDir { dir =>
      createJdk(dir, "amazon-corretto-11.jdk", "JAVA_VERSION=\"11.0.16.1\"")
      createJdk(dir, "temurin-11.jdk", "JAVA_VERSION=\"11.0.9\"")
      createJdk(dir, "temurin-17.jdk", "JAVA_VERSION=\"17.0.4.1\"")
      Files.createDirectory(dir.resolve("jdk-11.0.16.jdk"))
      Files.createSymbolicLink(dir.resolve("jdk11"), dir.resolve("temurin-11.jdk"))
      Utils
        .names(JavaMajorVersion(11), dir.toFile, Utils.extractJdkVersion(dir.toFile))
        .map { case (name, _) => name } ====
        List("temurin-11.jdk", "jdk-11.0.16.jdk", "amazon-corretto-11.jdk")
    }

  private def releaseFile(baseDir: NioPath, name: String): NioPath =
    baseDir.resolve(name).resolve("Contents/Home/release")

  private def createJdk(baseDir: NioPath, name: String, release: String): Unit = {
    val file = releaseFile(baseDir, name)
    Files.createDirectories(file.getParent)
    Files.writeString(file, release)
    ()
  }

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
      /* Files.walk does not follow symbolic links. */
      Using.resource(Files.walk(dir))(_.iterator.asScala.toList).reverse.foreach(Files.delete)
    }
  }

}
