/***
 *   Copyright 2017 Rackspace US, Inc.
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */
package com.rackspace.com.papi.components.checker.step

import com.rackspace.com.papi.components.checker.servlet._
import com.rackspace.com.papi.components.checker.step.base.{Step, PushRepresentation, RepresentationException}
import com.rackspace.com.papi.components.checker.util.{ImmutableNamespaceContext, JSONConverter}

class PushJSON(id : String, label : String, name : String, expression : String,
               nc : ImmutableNamespaceContext, version : Int, priority : Long,
               next : Array[Step]) extends
    PushRepresentation (id, label, name, expression, nc, version, priority, true, "JSON", next) {

  override def pushRepresentation(req : CheckerServletRequest, rep : String) : Unit = {
    val node = JSONConverter.reader.readTree(rep)
    if (node == null) {
      throw new RepresentationException(s"Expecting $repCommonName at $expression but got an empty string.")
    }
    req.pushRepresentation(node)
  }
}
