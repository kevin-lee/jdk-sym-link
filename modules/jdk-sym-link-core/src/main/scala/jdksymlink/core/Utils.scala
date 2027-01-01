package jdksymlink.core

import cats.syntax.all.*
import data.*

import java.io.File
import java.nio.file.{Files, Path as NioPath}
import scala.jdk.CollectionConverters.*
import scala.sys.process.Process
import scala.util.Try

/** @author Kevin Lee
  * @since 2020-01-01
  */
object Utils {

  def isPositiveNumber(text: String): Boolean    = text.matches("""[1-9][\d]*""")
  def isNonNegativeNumber(text: String): Boolean = text.matches("""[\d]+""")

  def extractVersion(name: String): Option[NameAndVersion] = name match {
    case DefaultJdk.Before9Pattern(major, minor, patch) =>
      (name, VerStr.majorMinorPatch(major, Option(minor), Option(patch))).some
    case DefaultJdk.From9Pattern(major, minor, patch, additional) =>
      (name, VerStr(major, Option(minor), Option(patch), splitAdditional(additional), none, none)).some
    case DefaultJdk.From9PatternWithOnlyVersion(major) =>
      (name, VerStr.majorMinorPatch(major, None, None)).some
    case DefaultJdk.Before9AdoptOpenJdkPattern(major) =>
      (name, VerStr.majorMinorPatch(major, None, None)).some
    case _ =>
      none[NameAndVersion]
  }

  /** Parse the value of JAVA_VERSION in the release file of a JDK, e.g. 11.0.16.1 or 1.8.0_292 */
  def parseReleaseVersion(version: String): Option[VerStr] = version match {
    case DefaultJdk.ReleaseBefore9Pattern(major, minor, patch) =>
      VerStr.majorMinorPatch(major, Option(minor), Option(patch)).some
    case DefaultJdk.ReleaseFrom9Pattern(major, minor, patch, additional) =>
      VerStr(major, Option(minor), Option(patch), splitAdditional(additional), none, none).some
    case _ =>
      none[VerStr]
  }

  /** Get the version from the release file of the JDK, or from the folder name if the file gives no version.
    *
    * slink creates symbolic links such as jdk17 in the same folder. They must not be listed,
    * because slink can then create a link to itself. So a symbolic link must have a name which ends with .jdk.
    */
  def extractJdkVersion(javaBaseDir: File)(name: String): Option[NameAndVersion] = {
    val jdkDir       = javaBaseDir.toPath.resolve(name)
    val isCandidate  = name.endsWith(".jdk") || !(name.endsWith(".jre") || Files.isSymbolicLink(jdkDir))
    val maybeVersion =
      if (isCandidate) readReleaseVersion(jdkDir.resolve(DefaultJdk.ReleaseFilePath)) else none[VerStr]
    maybeVersion.map((name, _)).orElse(extractVersion(name))
  }

  private def readReleaseVersion(releaseFile: NioPath): Option[VerStr] =
    Try(Files.readAllLines(releaseFile).asScala.toList)
      .toOption
      .flatMap(_.collectFirst { case DefaultJdk.ReleaseJavaVersionPattern(version) => version })
      .flatMap(parseReleaseVersion)

  /* .1.1 => List("1", "1") */
  private def splitAdditional(additional: String): List[String] =
    additional.split("\\.").toList.filter(_.nonEmpty)

  def extractCoursierJavaVersion(name: String): Option[NameAndVersion] =
    name match {
      case Coursier.TemurinPattern(_, major, minor, patch) =>
        (name, VerStr.majorMinorPatch(major, Option(minor), Option(patch))).some
      case Coursier.AdoptOpenJdkPattern(major, minor, patch) =>
        (name, VerStr.majorMinorPatch(major, Option(minor), Option(patch))).some
      case Coursier.ZuluOpenJdkPattern(major, minor, patch) =>
        (name, VerStr.majorMinorPatch(major, Option(minor), Option(patch))).some
      case Coursier.AmazonCorrettoOpenJdkPattern(
             major,
             minor,
             _ // patch
           ) =>
        (name, VerStr.majorMinorPatch(major, Option(minor), none)).some
      case _ =>
        none[NameAndVersion]
    }

  def extractSdkManJavaVersion(name: String): Option[NameAndVersion] =
    name match {
      case SdkMan.SdkManJdkPattern(major, minor, patch, additional, variant, build) =>
        (
          name,
          VerStr(
            major,
            Option(minor),
            Option(patch),
            splitAdditional(additional),
            Option(variant).map(VerStr.Variant(_)),
            Option(build).map(VerStr.Build(_))
          )
        ).some
      case _ =>
        none[NameAndVersion]
    }

  def names(
    javaMajorVersion: JavaMajorVersion,
    javaBaseDirFile: File,
    versionExtractor: String => Option[NameAndVersion]
  ): List[NameAndVersion] =
    (Process(Seq("bash", "-c", "ls -d */"), Option(javaBaseDirFile))
      .lazyLines)
      .map(line => if (line.endsWith("/")) line.dropRight(1) else line)
      .map(versionExtractor)
      .foldLeft(List.empty[NameAndVersion]) {
        case (acc, Some(x @ (_, version))) if version.major === javaMajorVersion.value.toString =>
          acc :+ x
        case (acc, _) =>
          acc
      }
      .sortBy((_, version) => version)

}
