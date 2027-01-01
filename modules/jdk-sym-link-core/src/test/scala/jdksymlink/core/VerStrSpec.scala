package jdksymlink.core

import cats.syntax.all.*
import hedgehog.*
import hedgehog.runner.*
import jdksymlink.core.data.*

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
  )

  /* One pair for each case in which verStrOrdering compares numbers. */
  private def testOrdering(smaller: String, larger: String): Result =
    Result.all(
      List(
        (VerStr(smaller, none, none), VerStr(larger, none, none)),
        (VerStr("21", smaller.some, none), VerStr("21", larger.some, none)),
        (VerStr("21", smaller.some, none), VerStr("21", larger.some, "0".some)),
        (VerStr("21", larger.some, none), VerStr("21", larger.some, "0".some)),
        (VerStr("21", smaller.some, "0".some), VerStr("21", larger.some, none)),
        (VerStr("21", none, smaller.some), VerStr("21", none, larger.some)),
        (VerStr("21", smaller.some, "1".some), VerStr("21", larger.some, "0".some)),
        (VerStr("21", "0".some, smaller.some), VerStr("21", "0".some, larger.some)),
      ).flatMap { (lower, higher) =>
        val ordering = summon[Ordering[VerStr]]
        List(
          Result.assert(ordering.lt(lower, higher)).log(s"$lower should be before $higher"),
          Result.assert(ordering.gt(higher, lower)).log(s"$higher should be after $lower"),
          Result.assert(ordering.equiv(higher, higher)).log(s"$higher should be equal to itself"),
        )
      }
    )

}
