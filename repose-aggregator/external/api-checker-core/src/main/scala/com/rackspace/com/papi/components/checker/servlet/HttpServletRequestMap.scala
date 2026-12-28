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


package com.rackspace.com.papi.components.checker.servlet

import java.util
import jakarta.servlet.http.HttpServletRequest
import scala.jdk.CollectionConverters._

/** Read-only request fields for Saxon's request variable. */
class HttpServletRequestMap(protected val request: HttpServletRequest) extends util.AbstractMap[String, Object] {
  private def headers: util.Map[String, util.List[String]] = {
    val values = new util.TreeMap[String, util.List[String]](String.CASE_INSENSITIVE_ORDER)
    Option(request.getHeaderNames).foreach { names =>
      names.asScala.foreach { name =>
        val entries = Option(request.getHeaders(name)).iterator.flatMap(_.asScala).toList
        values.put(name.toLowerCase(util.Locale.ROOT), entries.asJava)
      }
    }
    util.Collections.unmodifiableMap(values)
  }

  private val fields = Map[String, Object](
    "method" -> request.getMethod,
    "uri" -> request.getRequestURI,
    "headers" -> headers
  ).asJava

  override def entrySet(): util.Set[util.Map.Entry[String, Object]] = fields.entrySet()
}
