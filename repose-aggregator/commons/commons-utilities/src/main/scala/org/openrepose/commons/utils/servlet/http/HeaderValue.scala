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
package org.openrepose.commons.utils.servlet.http

case class HeaderValue(headerValue: String) {
  val value: String = headerValue.takeWhile(_ != ';')
  val quality: Double = {
    if (value.length == headerValue.length) 1.0
    else {
      val parameters = headerValue.split(";").iterator.drop(1)
      val qualityParameter = parameters.find(_.takeWhile(_ != '=').trim.equalsIgnoreCase("q"))
      try qualityParameter.fold(1.0)(_.split("=", 2).last.toDouble)
      catch {
        case e: NumberFormatException => throw new QualityFormatException("Quality was an unparseable value", e)
      }
    }
  }
}

object HeaderValue {
  private[http] def split(values: Seq[String]): List[String] =
    values.iterator.flatMap(_.split(",")).map(_.trim).toList

  // Keep ties in wire order without retaining a group for every lower quality.
  private[http] def preferred(values: Seq[String]): List[HeaderValue] = {
    val result = List.newBuilder[HeaderValue]
    var best = Double.NegativeInfinity
    values.foreach { raw =>
      val header = HeaderValue(raw)
      val rank = java.lang.Double.compare(header.quality, best)
      if (rank > 0) {
        result.clear()
        best = header.quality
      }
      if (rank >= 0) result += header
    }
    result.result()
  }
}
