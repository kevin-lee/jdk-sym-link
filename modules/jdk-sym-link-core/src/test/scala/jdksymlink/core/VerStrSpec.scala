package jdksymlink.core

import cats.syntax.all.*
import extras.render.syntax.*
import hedgehog.*
import hedgehog.runner.*
import jdksymlink.core.data.*

/** @author Kevin Lee
  * @since 2027-01-01
  */
object VerStrSpec extends Properties {

  override def tests: List[Test] = List(
    example(
      "VerStr should be sorted by number, not by text",
      testOrdering("2", "10")
    ),
    example(
      "VerStr should be sorted by number when a number is Int.MaxValue",
      testOrdering("2147483646", "2147483647")
    ),
    example(
      "VerStr should be sorted by number when a number is larger than Int.MaxValue",
      testOrdering("2147483647", "2147483648")
    ),
    example(
      "VerStr should be sorted by number when a number is larger than Long.MaxValue",
      testOrdering("9223372036854775807", "10000000000000000000")
    ),
    example(
      "Ordering[VerStr] should compare the major, minor and patch as numbers and put a missing one first",
      testOrderingMajorMinorPatch
    ),
    example(
      "Render[VerStr] should render the major, minor and patch",
      testRenderMajorMinorPatch
    ),
    example(
      "Ordering[VerStr] should compare the additional components, the build and the variant",
      testOrderingFullVersion
    ),
    example(
      "Ordering[VerStr] should sort the JDKs in the same order for every order of the input",
      testOrderingPermutations
    ),
    example(
      "Ordering[VerStr] should compare numbers which are too large for Int",
      testOrderingLargeNumbers
    ),
    example(
      "Render[VerStr] should render the SDKMAN! version without the vendor",
      testRenderFullVersion
    ),
  )

  /* One pair for each case in which verStrOrdering compares numbers. */
  private def testOrdering(smaller: String, larger: String): Result =
    Result.all(
      List(
        (VerStr.majorMinorPatch(smaller, none, none), VerStr.majorMinorPatch(larger, none, none)),
        (VerStr.majorMinorPatch("21", smaller.some, none), VerStr.majorMinorPatch("21", larger.some, none)),
        (VerStr.majorMinorPatch("21", smaller.some, none), VerStr.majorMinorPatch("21", larger.some, "0".some)),
        (VerStr.majorMinorPatch("21", larger.some, none), VerStr.majorMinorPatch("21", larger.some, "0".some)),
        (VerStr.majorMinorPatch("21", smaller.some, "0".some), VerStr.majorMinorPatch("21", larger.some, none)),
        (VerStr.majorMinorPatch("21", none, smaller.some), VerStr.majorMinorPatch("21", none, larger.some)),
        (VerStr.majorMinorPatch("21", smaller.some, "1".some), VerStr.majorMinorPatch("21", larger.some, "0".some)),
        (VerStr.majorMinorPatch("21", "0".some, smaller.some), VerStr.majorMinorPatch("21", "0".some, larger.some)),
      ).flatMap { (lower, higher) =>
        val ordering = summon[Ordering[VerStr]]
        List(
          Result.assert(ordering.lt(lower, higher)).log(s"$lower should be before $higher"),
          Result.assert(ordering.gt(higher, lower)).log(s"$higher should be after $lower"),
          Result.assert(ordering.equiv(higher, higher)).log(s"$higher should be equal to itself"),
        )
      }
    )

  /* Every pair is compared, so the result does not depend on the order of the input. */
  private def assertStrictOrder(expected: List[VerStr]): Result = {
    val indexed = expected.zipWithIndex
    Result.all(
      for {
        (x, i) <- indexed
        (y, j) <- indexed
      } yield (Ordering[VerStr].compare(x, y).sign ==== i.compare(j).sign).log(s"x: ${x.render}, y: ${y.render}")
    )
  }

  def testOrderingMajorMinorPatch: Result =
    assertStrictOrder(
      List(
        VerStr.majorMinorPatch("8", "0".some, "504".some),
        VerStr.majorMinorPatch("11", none, none),
        VerStr.majorMinorPatch("21", none, none),
        VerStr.majorMinorPatch("21", none, "5".some),
        VerStr.majorMinorPatch("21", none, "12".some),
        VerStr.majorMinorPatch("21", "0".some, none),
        VerStr.majorMinorPatch("21", "0".some, "2".some),
        VerStr.majorMinorPatch("21", "0".some, "13".some),
        VerStr.majorMinorPatch("21", "2".some, none),
        VerStr.majorMinorPatch("21", "2".some, "0".some),
        VerStr.majorMinorPatch("21", "10".some, none),
        VerStr.majorMinorPatch("21", "10".some, "1".some),
      )
    )

  def testRenderMajorMinorPatch: Result =
    Result.all(
      List(
        (VerStr.majorMinorPatch("21", none, none), "21"),
        (VerStr.majorMinorPatch("21", "0".some, none), "21.0"),
        (VerStr.majorMinorPatch("21", "0".some, "13".some), "21.0.13"),
      ).map { case (version, expected) => version.render ==== expected }
    )

  private def sdkManVersions(names: List[String]): List[VerStr] =
    names.flatMap(Utils.extractSdkManJavaVersion).map { case (_, version) => version }

  def testOrderingFullVersion: Result = {
    val names    = List(
      "21.ea.22-open",
      "21.rc.1-open",
      "21-open",
      "21.0.r25-nik",
      "21.0-open",
      "21.0.0.0+ea.3-open",
      "21.0.0.0+ea.29-open",
      "21.0.0.0-graal",
      "21.0.0.0+35-open",
      "21.0.13.r25-mandrel",
      "21.0.13-tem",
      "21.0.13+1-sapmchn",
      "21.0.13.0+9-zulu",
      "21.0.13.0-fx+9-zulu",
      "21.0.13.0+9.1-amzn",
      "21.0.13.1-sapmchn",
      "21.0.13.1+2-tem",
      "21.0.13.1-crac+2-zulu",
      "21.0.13.1-fx+2-zulu",
      "21.0.13.1+10-tem",
      "21.0.13.1.1+1-amzn",
      "21.0.13.2+1-tem",
      "21.0.13.10+1-tem",
      "21.0.14-tem",
    )
    val versions = sdkManVersions(names)
    Result.all(List(versions.length ==== names.length, assertStrictOrder(versions)))
  }

  /* The names are from a comment on https://github.com/kevin-lee/jdk-sym-link/issues/622 */
  def testOrderingPermutations: Result = {
    val expected = List(
      "21.0.13.0+9-zulu",
      "21.0.13.1+2-tem",
      "21.0.13.1+10-tem",
      "21.0.13.1.1+1-amzn",
      "21.0.13.2+1-tem",
      "21.0.13.10+1-tem",
    )
    val wrong    = expected
      .permutations
      .map(
        _.flatMap(Utils.extractSdkManJavaVersion).sortBy { case (_, version) => version }.map { case (name, _) => name }
      )
      .filterNot(_ === expected)
      .toList
    wrong.length ==== 0
  }

  def testOrderingLargeNumbers: Result =
    assertStrictOrder(
      sdkManVersions(
        List(
          "21.0.13.1+1163136-jbr",
          "21.0.13.1+20261231235959-jbr",
          "21.0.13.20261231235959-open",
          "21.0.20261231235959-open",
          "21.20261231235959-open",
        )
      )
    )

  def testRenderFullVersion: Result =
    Result.all(
      List(
        ("21-open", "21"),
        ("21.0.13-tem", "21.0.13"),
        ("21.0.13.0+9-zulu", "21.0.13.0+9"),
        ("21.0.13.1+2-tem", "21.0.13.1+2"),
        ("11.0.33.1.1-amzn", "11.0.33.1.1"),
        ("17.0.21.0-fx+3.1-zulu", "17.0.21.0-fx+3.1"),
        ("17.0.21.1.1-crac+1-zulu", "17.0.21.1.1-crac+1"),
        ("26.0.2.0-fx-zulu", "26.0.2.0-fx"),
        ("28.0.0.0+ea.29-open", "28.0.0.0+ea.29"),
        ("27.ea.22-open", "27.ea.22"),
        ("21.0.13+2-fx-tem", "21.0.13+2-fx"),
        ("25.0.2.r25-mandrel", "25.0.2.r25"),
      ).map {
        case (name, expected) =>
          Utils.extractSdkManJavaVersion(name).map { case (_, version) => version.render } ==== Some(expected)
      }
    )

}
