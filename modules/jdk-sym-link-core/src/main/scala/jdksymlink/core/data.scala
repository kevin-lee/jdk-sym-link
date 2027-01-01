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
    val From9Pattern: Regex                = """[^-]+-(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-[^\.]+)?\.jdk$""".r
    val From9PatternWithOnlyVersion: Regex = """^jdk-(\d+)\.jdk$""".r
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
     */
    val SdkManJdkPattern: Regex =
      """(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:\.\w+)*(?:[-+]\w+(?:\.\w+)*)*-\w+""".r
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

  final case class VerStr(
    major: String,
    minor: Option[String],
    patch: Option[String]
  ) derives CanEqual,
        Eq,
        Show

  object VerStr {

    given renderVerStr: Render[VerStr] with {
      def render(verStr: VerStr): String =
        s"${verStr.major}${verStr.minor.fold("")("." + _)}${verStr.patch.fold("")("." + _)}"
    }

    given verStrOrdering: Ordering[VerStr] with {
      def compare(x: VerStr, y: VerStr): Int = (x, y) match {
        case (VerStr(v1, m1, mn1), VerStr(v2, m2, mn2)) =>
          val v = BigInt(v1).compare(BigInt(v2))
          if (v != 0) {
            v
          } else {

            ((m1, mn1), (m2, mn2)) match {
              case ((None, None), (None, None)) =>
                0
              case ((None, None), (Some(_), Some(_))) =>
                -1
              case ((None, None), (None, Some(_))) =>
                -1
              case ((None, None), (Some(_), None)) =>
                -1
              case ((Some(_), Some(_)), (None, None)) =>
                1
              case ((None, Some(_)), (None, None)) =>
                1
              case ((Some(_), None), (None, None)) =>
                1
              case ((Some(_), None), (None, Some(_))) =>
                1
              case ((None, Some(_)), (Some(_), None)) =>
                -1
              case ((None, Some(_)), (Some(_), Some(_))) =>
                -1

              case ((Some(major1), None), (Some(major2), Some(_))) =>
                val m = BigInt(major1).compareTo(BigInt(major2))
                if (m === 0)
                  -1
                else
                  m

              case ((Some(_), Some(_)), (None, Some(_))) =>
                1

              case ((Some(major1), Some(_)), (Some(major2), None)) =>
                val m = BigInt(major1).compareTo(BigInt(major2))
                if (m === 0)
                  1
                else
                  m

              case ((None, Some(minor1)), (None, Some(minor2))) =>
                BigInt(minor1).compareTo(BigInt(minor2))

              case ((Some(major1), None), (Some(major2), None)) =>
                BigInt(major1).compare(BigInt(major2))

              case ((Some(major1), Some(minor1)), (Some(major2), Some(minor2))) =>
                val majorNumber1 = BigInt(major1)
                val majorNumber2 = BigInt(major2)
                val minorNumber1 = BigInt(minor1)
                val minorNumber2 = BigInt(minor2)
                val major        = majorNumber1.compare(majorNumber2)
                if (major != 0)
                  major
                else
                  minorNumber1.compare(minorNumber2)
            }

          }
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
