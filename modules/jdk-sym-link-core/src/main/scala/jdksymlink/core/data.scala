package jdksymlink.core

import cats.*
import cats.derived.*

import java.io.File
import cats.syntax.all.*
import extras.render.Render

import scala.util.matching.Regex
import scala.util.Try
import refined4s.Newtype
import refined4s.modules.cats.derivation.CatsEqShow
import refined4s.modules.extras.derivation.*

/** @author Kevin Lee
  * @since 2015-04-03
  */
object data {

  type Path = Path.Type
  object Path extends Newtype[String], CatsEqShow[String] {

    extension (path: Path) {

      def dirExist: Boolean = {
        import sys.process.*
        List("[", "-d", path.value, "]").! === 0
      }

      def fileExist: Boolean = {
        import sys.process.*
        List("[", "-f", path.value, "]").! === 0
      }

      def nonEmptyInside: Boolean = {
        import sys.process.*
        s"ls -A ${path.value}".lazyLines.nonEmpty
      }
    }
  }

  type JvmBaseDirPath = JvmBaseDirPath.Type
  object JvmBaseDirPath extends Newtype[String], CatsEqShow[String] {

    extension (jvmBaseDirPath: JvmBaseDirPath) {
      def toPath: Path = Path(jvmBaseDirPath.value)
    }
  }

  object DefaultJdk {
    val JavaBaseDirPath: JvmBaseDirPath = JvmBaseDirPath("/Library/Java/JavaVirtualMachines")
    lazy val javaBaseDirFile: File      = new File(JavaBaseDirPath.value)

    val Before9Pattern: Regex              = """[^-]+1\.(\d)\.(\d)_(\d+)\.jdk$""".r
    val Before9AdoptOpenJdkPattern: Regex  = """adoptopenjdk-(\d+)\.jdk$""".r
    /* The additional components are captured with their dots, e.g. .1 of jdk-11.0.16.1.jdk */
    val From9Pattern: Regex                =
      """[^-]+-(\d+)(?:\.(\d+))?(?:\.(\d+))?((?:\.\d+)*)(?:-[^\.]+)?\.jdk$""".r
    val From9PatternWithOnlyVersion: Regex = """^jdk-(\d+)\.jdk$""".r

    val ReleaseFilePath: String = "Contents/Home/release"

    /* e.g. JAVA_VERSION="11.0.16.1" in the release file */
    val ReleaseJavaVersionPattern: Regex = """JAVA_VERSION="?([^"]+)"?""".r

    /* e.g. 1.8.0_292 */
    val ReleaseBefore9Pattern: Regex = """1\.(\d+)(?:\.(\d+))?(?:_(\d+))?(?:-.*)?""".r

    /* e.g. 17, 11.0.16.1. The additional components are captured with their dots. */
    val ReleaseFrom9Pattern: Regex = """(\d+)(?:\.(\d+))?(?:\.(\d+))?((?:\.\d+)*)(?:-.*)?""".r
  }

  object SdkMan {
    /* Do not change it to val. If it's val, the native build gets the HOME of the build environment. */
    def homeDir: String = sys.env("HOME")

    /* Do not change it to val. If it's val, the native build uses the HOME of the build environment. */
    lazy val JavaBaseDirPath: JvmBaseDirPath = JvmBaseDirPath(s"$homeDir/.sdkman/candidates/java")
    lazy val javaBaseDirFile: File           = new File(JavaBaseDirPath.value)

    /* <major>[.<minor>[.<patch>]][.<additional>]*[-<variant>][+<build>]-<vendor>
     * e.g. 21.0.2-graalce, 21.0.13.1+2-tem, 11.0.33.1.1-amzn, 17.0.21.0-fx+3.1-zulu, 27.ea.22-open
     * The minor and patch are captured only when they are numbers.
     * The additional components are captured with their dots (.1.1), the variant without the first hyphen (fx),
     * and the build without the plus sign (3.1).
     */
    val SdkManJdkPattern: Regex = {
      val part    = """\w+(?:\.\w+)*"""
      val numbers = """(\d+)(?:\.(\d+))?(?:\.(\d+))?"""
      s"""$numbers((?:\\.\\w+)*)(?:-($part(?:-$part)*))?(?:\\+($part(?:[-+]$part)*))?-\\w+""".r
    }
  }

  object Coursier {
    def homeDir: String = sys.env("HOME")

    lazy val CoursierJavaBaseDirPath       = JvmBaseDirPath(s"$homeDir/Library/Caches/Coursier/jvm")
    lazy val coursierJavaBaseDirFile: File = new File(CoursierJavaBaseDirPath.value)
//    temurin-debugimage:1.8.0-302
    val TemurinPattern                     = """temurin(-[a-zA-Z]+)?@(?:\d+)\.(\d+)(?:\.(\d+))?(?:[-\.]([\d]+))?""".r
    val AdoptOpenJdkPattern                = """adopt@(?:\d+)\.(\d+)\.(\d+)(?:-)([\d]+)?""".r
    val ZuluOpenJdkPattern                 = """zulu@(?:\d+)\.(\d+)\.(\d+)(?:-)([\d]+)?""".r
    val AmazonCorrettoOpenJdkPattern       = """amazon-corretto@(?:\d+)\.(\d+)\.(\d+)(?:-)((?:[\d]+)(?:\.[\d]+)*)?""".r
  }

  type JavaMajorVersion = JavaMajorVersion.Type
  object JavaMajorVersion extends Newtype[Int], CatsEqShow[Int], ExtrasRender[Int]

  type NameAndVersion = (String, VerStr)

  /** @param additional the components after the patch, e.g. List("1", "1") of 11.0.33.1.1
    */
  final case class VerStr(
    major: String,
    minor: Option[String],
    patch: Option[String],
    additional: List[String],
    variant: Option[VerStr.Variant],
    build: Option[VerStr.Build]
  ) derives CanEqual,
        Eq,
        Show

  object VerStr {

    /** e.g. fx of 17.0.21.0-fx+3.1 */
    type Variant = Variant.Type
    object Variant extends Newtype[String], CatsEqShow[String]

    /** e.g. 3.1 of 17.0.21.0-fx+3.1 */
    type Build = Build.Type
    object Build extends Newtype[String], CatsEqShow[String]

    def majorMinorPatch(major: String, minor: Option[String], patch: Option[String]): VerStr =
      VerStr(major, minor, patch, List.empty, none, none)

    given renderVerStr: Render[VerStr] with {
      def render(verStr: VerStr): String = {
        val components = (verStr.major :: verStr.minor.toList ++ verStr.patch.toList ++ verStr.additional).mkString(".")
        val variant    = verStr.variant.fold("")("-" + _.value)
        val build      = verStr.build.fold("")("+" + _.value)
        s"$components$variant$build"
      }
    }

    /* The order of the cases is the order of the parts.
     * Text is before the end, so an early access build is before the release: 28.0.0.0+ea.29, 28.0.0.0, 28.0.0.0+36
     */
    private enum Part derives CanEqual {
      case Text(value: String)
      case End
      case Number(value: BigInt)
    }

    private object Part {
      def fromStrings(parts: List[String]): List[Part] =
        parts.map(part => if part.forall(_.isDigit) then Number(BigInt(part)) else Text(part)) :+ End

      given partOrdering: Ordering[Part] with {
        def compare(x: Part, y: Part): Int = (x, y) match {
          case (Text(a), Text(b)) => a.compare(b)
          case (Number(a), Number(b)) => a.compare(b)
          case (Text(_) | End | Number(_), Text(_) | End | Number(_)) => x.ordinal.compare(y.ordinal)
        }
      }
    }

    given verStrOrdering: Ordering[VerStr] = {
      import scala.math.Ordering.Implicits.seqOrdering
      Ordering.by { verStr =>
        (
          BigInt(verStr.major),
          verStr.minor.map(BigInt(_)),
          verStr.patch.map(BigInt(_)),
          Part.fromStrings(verStr.additional),
          Part.fromStrings(verStr.build.toList.flatMap(_.value.split("[^\\w]"))),
          verStr.variant.map(_.value)
        )
      }
    }

  }

  final case class DotSeparatedVersion(value: String, rest: List[String]) derives CanEqual, Eq, Show
  object DotSeparatedVersion {

    def parse(version: String): Either[DotSeparatedVersion.ParseError, DotSeparatedVersion] =
      Try(version.split("\\.").toList)
        .toEither
        .left
        .map { err =>
          DotSeparatedVersion.ParseError(version, err.getMessage)
        }
        .flatMap {
          case v1 :: vs =>
            Right(DotSeparatedVersion(v1, vs))
          case Nil =>
            Left(DotSeparatedVersion.ParseError(version, "No version found"))
        }

    final case class ParseError(value: String, error: String) derives CanEqual, Eq, Show
    object ParseError {
      extension (parseError: ParseError) {
        def render: String = s"DotSeparatedVersion.ParseError(value=${parseError.value}, error=${parseError.error})"
      }
    }
  }

}
