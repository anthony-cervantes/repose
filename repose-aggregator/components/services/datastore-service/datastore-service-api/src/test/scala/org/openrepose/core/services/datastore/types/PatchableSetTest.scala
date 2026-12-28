/*
 * _=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=
 * Repose
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Copyright (C) 2010 - 2015 Rackspace US, Inc.
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * =_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=_
 */
package org.openrepose.core.services.datastore.types

import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner

@RunWith(classOf[JUnitRunner])
class PatchableSetTest extends AnyFunSuite with Matchers {
  test("the first patch creates a set with its value") {
    SetPatch("token").newFromPatch() shouldBe Set("token")
  }

  test("empty creates an empty set") {
    PatchableSet.empty[Int] shouldBe empty
  }

  test("the constructor keeps each distinct value") {
    PatchableSet(1, 2, 3, 4, 5, 1) shouldBe Set(1, 2, 3, 4, 5)
  }

  test("a patch updates the set and returns an independent snapshot") {
    val original = PatchableSet(1)
    val snapshot = original.applyPatch(SetPatch(2))
    original shouldBe Set(1, 2)
    snapshot should not be theSameInstanceAs(original)
    original.applyPatch(SetPatch(3))
    snapshot shouldBe Set(1, 2)
    snapshot.clear()
    original shouldBe Set(1, 2, 3)
  }
}
