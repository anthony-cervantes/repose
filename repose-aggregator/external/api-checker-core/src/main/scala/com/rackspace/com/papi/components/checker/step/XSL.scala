/***
 *   Copyright 2014 Rackspace US, Inc.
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

import jakarta.servlet.FilterChain
import javax.xml.parsers.DocumentBuilder
import javax.xml.transform.{ErrorListener, Source, Templates, Transformer, TransformerException}
import javax.xml.transform.dom.{DOMResult, DOMSource}
import javax.xml.transform.stream.StreamSource

import com.rackspace.com.papi.components.checker.servlet._
import com.rackspace.com.papi.components.checker.step.base.{ConnectedStep, Step, StepContext}
import com.rackspace.com.papi.components.checker.util.TransformPool.{borrowTransformer, returnTransformer}
import com.rackspace.com.papi.components.checker.util.XMLParserPool.{borrowParser, returnParser}


class XSL(id : String, label : String, templates : Templates, val priority : Long, next : Array[Step]) extends ConnectedStep(id, label, next) {
  override val mismatchMessage : String = "Error while performing translation"

  override def checkStep(req : CheckerServletRequest, resp : CheckerServletResponse, chain : FilterChain, context : StepContext) : Option[StepContext] = {
    var ret : Option[StepContext] = Some(context)
    var parser : DocumentBuilder = null
    var transform : Transformer = null
    val capture = new TransformErrorCapture
    var error : Exception = null

    try {
      transform = borrowTransformer(templates)

      //
      //  We create a new document because Saxon doesn't pool
      //  DocumentBuilders and letting saxon create a new builder
      //  slows things down.
      //
      parser = borrowParser
      val result = parser.newDocument()
      returnParser(parser) ; parser = null

      val source : Source = {
        if (req.parsedXML != null) {
          new DOMSource(req.parsedXML)
        } else {
          new StreamSource(req.getInputStream)
        }
      }

      transform.setErrorListener (capture)
      transform.transform (source, new DOMResult(result))
      req.parsedXML = result
    } catch {
      case e : Exception => error = e
    } finally {
      if (transform != null) returnTransformer(templates, transform)
      if (parser != null) returnParser(parser)
    }

    if (capture.error.isDefined) {
      req.contentError(capture.error.get, capture.code.get, priority)
      ret = None
    } else if (error != null) {
      req.contentError = error
      req.contentErrorPriority = priority
      ret = None
    }

    ret
  }
}

object TransformErrorCapture {
  // A transform can put a status marker such as C:422:C in its diagnostic.
  val errorCode = "C:(\\d+):C".r
  val DEFAULT_ERROR_CODE = 400
}

private class TransformErrorCapture extends ErrorListener {
  import TransformErrorCapture._

  var error: Option[TransformerException] = None
  var code: Option[Int] = None
  private var warningMessage: Option[String] = None

  override def warning(exception: TransformerException): Unit =
    warningMessage = Option(exception.getMessage)

  override def error(exception: TransformerException): Unit = record(exception, "xsl:message")
  override def fatalError(exception: TransformerException): Unit = record(exception, "termination")

  private def record(exception: TransformerException, marker: String): Unit = {
    if (error.isDefined) return

    val diagnostic = warningMessage.filter(_ => Option(exception.getMessage).exists(_.contains(marker)))
      .map(message => new TransformerException(message, exception)).getOrElse(exception)
    val text = Option(diagnostic.getMessage).getOrElse("")
    val status = errorCode.findFirstMatchIn(text)
    code = Some(status.fold(DEFAULT_ERROR_CODE)(_.group(1).toInt))
    error = Some(if (status.isDefined) new TransformerException(errorCode.replaceAllIn(text, ""), diagnostic)
                 else diagnostic)
  }
}
