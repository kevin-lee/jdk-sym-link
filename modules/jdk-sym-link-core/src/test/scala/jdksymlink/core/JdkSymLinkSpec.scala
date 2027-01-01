package jdksymlink.core

import cats.data.NonEmptyList
import effectie.instances.tries.fx.given
import hedgehog.*
import hedgehog.runner.*
import jdksymlink.core.data.*

import java.io.{ByteArrayOutputStream, PrintStream, StringReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path as NioPath}
import scala.util.{Success, Try, Using}

object JdkSymLinkSpec extends Properties {

  override def tests: List[Test] = List(
    example(
      "slink should cancel when the input ends at the version prompt",
      testCancellation("", 0)
    ),
    example(
      "slink should cancel when the input ends after an invalid answer",
      testCancellation("n\n", 1)
    ),
    example(
      "slink should cancel when the input ends after an empty or out-of-range answer",
      Result.all(List("\n", "-1\n", "2\n").map(testCancellation(_, 1)))
    ),
    example(
      "slink should still accept c and C for cancellation",
      Result.all(List("c\n", "C\n").map(testCancellation(_, 0)))
    ),
    example(
      "slink should still accept cancellation after an invalid answer",
      Result.all(List("n\nc\n", "n\nC\n").map(testCancellation(_, 1)))
    ),
    example(
      "slink should still select a valid JDK and allow declining confirmation",
      Result.all(List(0, 1).map(index => testSelection(s"$index\nn\n", index, 0)))
    ),
    example(
      "slink should still select a valid JDK after an invalid answer",
      testSelection("n\n1\nn\n", 1, 1)
    ),
    example(
      "slink should still ask again after Int.MaxValue or a number with a sign",
      Result.all(List("2147483647\n", "+1\n").map(testCancellation(_, 1)))
    ),
    example(
      "slink should still select a valid JDK when the number has leading zeros",
      Result.all(
        List(("00\nn\n", 0), ("000000000000001\nn\n", 1)).map((input, index) => testSelection(input, index, 0))
      )
    ),
    example(
      "slink should ask again after a number larger than Int.MaxValue",
      Result.all(tooLargeNumbers.map(number => testCancellation(s"$number\nc\n", 1)))
    ),
    example(
      "slink should select a valid JDK after a number larger than Int.MaxValue",
      Result.all(tooLargeNumbers.map(number => testSelection(s"$number\n1\nn\n", 1, 1)))
    ),
  )

  private val jdkNames     = List("21.0.2-tem", "21.0.13-tem")
  private val retryMessage = "Please enter a number on the list:"

  /* Int.MaxValue + 1, the number in issue #625 and Long.MaxValue + 1 */
  private val tooLargeNumbers = List("2147483648", "99999999999", "9223372036854775808")

  private def testCancellation(input: String, expectedRetries: Int): Result =
    withJdks { (source, target) =>
      val (result, output) = slinkWithInput(input, source, target)
      Result.all(
        List(
          result.map(_.isRight) ==== Success(true),
          Result.assert(output.contains("Cancelled.")),
          Result.assert(!output.contains("You chose '")),
          output.sliding(retryMessage.length).count(_ == retryMessage) ==== expectedRetries,
          source.toFile.list.toList.sorted ==== jdkNames.sorted,
          target.toFile.list.toList ==== List.empty[String],
        )
      )
    }

  private def testSelection(input: String, index: Int, expectedRetries: Int): Result =
    withJdks { (source, target) =>
      val (result, output) = slinkWithInput(input, source, target)
      Result.all(
        List(
          result.map(_.isRight) ==== Success(true),
          Result.assert(output.contains(s"You chose '${jdkNames(index)}'.")),
          Result.assert(output.contains("Would you like to proceed? (y / n)")),
          Result.assert(output.contains("Cancelled.")),
          output.sliding(retryMessage.length).count(_ == retryMessage) ==== expectedRetries,
          source.toFile.list.toList.sorted ==== jdkNames.sorted,
          target.toFile.list.toList ==== List.empty[String],
        )
      )
    }

  private def slinkWithInput(
    input: String,
    source: NioPath,
    target: NioPath
  ): (Try[Either[JdkSymLinkError, Unit]], String) = {
    val output = new ByteArrayOutputStream()
    val result = Using.resource(new StringReader(input)) { in =>
      Using.resource(new PrintStream(output, true, UTF_8)) { out =>
        Console.withIn(in) {
          Console.withOut(out) {
            JdkSymLink[Try].slink(
              JavaMajorVersion(21),
              NonEmptyList.one((JvmBaseDirPath(source.toString), Utils.extractSdkManJavaVersion)),
              target.toFile
            )
          }
        }
      }
    }
    (result, output.toString(UTF_8))
  }

  private def withJdks[A](f: (NioPath, NioPath) => A): A = {
    val directory = Files.createTempDirectory("jdk-sym-link-eof-test")
    val source    = Files.createDirectory(directory.resolve("source"))
    val target    = Files.createDirectory(directory.resolve("target"))
    val jdks      = jdkNames.map(name => Files.createDirectory(source.resolve(name)))
    try f(source, target)
    finally {
      jdks.foreach(Files.delete)
      Files.delete(source)
      Files.delete(target)
      Files.delete(directory)
    }
  }

}
