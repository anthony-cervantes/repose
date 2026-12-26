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
package com.rackspace.com.papi.components.checker.step

import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import javax.xml.transform.TransformerException

import com.rackspace.com.papi.components.checker.Config
import com.rackspace.com.papi.components.checker.step.base.{ConnectedStep, Step}
import com.rackspace.com.papi.components.checker.step.startend._
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.{InputSource, SAXParseException}

@RunWith(classOf[JUnitRunner])
class StepHandlerTest extends AnyFunSuite {
  private def parse(steps: String*): Seq[ConnectedStep] = {
    val ids = steps.indices.map(i => s"s$i")
    val definitions = steps.zip(ids).map { case (attributes, id) =>
      s"""<step id="$id" $attributes next="ok"/>"""
    }
    val parsed = read(ids.mkString(" "), definitions.mkString).map(_.asInstanceOf[ConnectedStep])
    assert(parsed.map(_.id) == ids)
    assert(parsed.forall(_.next.map(_.id).toList == List("ok")))
    parsed
  }

  private def read(ids: String, definitions: String, grammar: String = ""): Seq[Step] = {
    val checker =
      s"""<checker xmlns="http://www.rackspace.com/repose/wadl/checker" xmlns:xs="http://www.w3.org/2001/XMLSchema">
         |  $grammar
         |  <step id="start" type="START" next="$ids"/>
         |  $definitions
         |  <step id="ok" type="ACCEPT"/>
         |</checker>""".stripMargin
    val handler = new StepHandler()
    val reader = SAXParserFactory.newDefaultNSInstance().newSAXParser().getXMLReader
    reader.setContentHandler(handler)
    reader.parse(new InputSource(new StringReader(checker)))
    handler.step.asInstanceOf[ConnectedStep].next.toSeq
  }

  test("URL and method failure steps distinguish missing matches from regex and schema alternatives") {
    val cases = Seq(
      """type="URL_FAIL" """ -> classOf[URLFail],
      """type="URL_FAIL" notMatch="api" """ -> classOf[URLFailMatch],
      """type="URL_FAIL" notTypes="xs:int" """ -> classOf[URLFailXSD],
      """type="URL_FAIL" notMatch="api" notTypes="xs:int xs:date" """ -> classOf[URLFailXSDMatch],
      """type="METHOD_FAIL" """ -> classOf[MethodFail],
      """type="METHOD_FAIL" notMatch="GET" """ -> classOf[MethodFailMatch],
      """type="REQ_TYPE_FAIL" notMatch="text/plain" """ -> classOf[ReqTypeFail],
      """type="CONTENT_FAIL" """ -> classOf[ContentFail])
    val ids = cases.indices.map(i => s"failure$i")
    val nodes = ids.zip(cases).map { case (id, (attrs, _)) => s"""<step id="$id" $attrs/>""" }
    val steps = read(ids.mkString(" "), nodes.mkString)
    assert(steps.map(_.getClass) == cases.map(_._2))
  }

  test("request, transformation and header actions link forwards to the accept step") {
    val steps = parse(
      """type="URL" match="resources" """,
      """type="URLXSD" match="xs:int" """,
      """type="METHOD" match="GET" """,
      """type="REQ_TYPE" match="text/plain" """,
      """type="WELL_XML" """,
      """type="WELL_JSON" """,
      """type="XSD" transform="true" """,
      """type="SET_HEADER" name="X-A" value="a" """,
      """type="SET_HEADER_ALWAYS" name="X-B" value="b" """,
      """type="POP_REP" """)
    assert(steps.map(_.getClass) == Seq(classOf[URI], classOf[URIXSD], classOf[Method], classOf[ReqType],
      classOf[WellFormedXML], classOf[WellFormedJSON], classOf[XSD], classOf[SetHeader], classOf[SetHeaderAlways], classOf[PopRep]))

    val stylesheet = read("x", """<step id="x" type="XSL" next="ok" version="2">
      |  <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="2.0">
      |    <xsl:template match="/"><result/></xsl:template>
      |  </xsl:stylesheet>
      |</step>""".stripMargin)
    assert(stylesheet.head.asInstanceOf[XSL].next.head.isInstanceOf[Accept])
  }

  test("inline XML and JSON grammars supply their own validators") {
    val custom = """<step xmlns:t="urn:types" id="uri" type="URLXSD" match="t:Key" next="ok"/>"""
    intercept[SAXParseException](read("uri", custom))

    val grammar =
      """<grammar>
        |  <xs:schema targetNamespace="urn:types">
        |    <xs:simpleType name="Key"><xs:restriction base="xs:string"/></xs:simpleType>
        |  </xs:schema>
        |</grammar>
        |<grammar type="SCHEMA_JSON">{"type":"object"}</grammar>""".stripMargin
    val nodes = read("uri json", custom + """<step id="json" type="JSON_SCHEMA" next="ok"/>""", grammar)
    assert(nodes.head.isInstanceOf[URIXSD])
    assert(nodes.last.isInstanceOf[JSONSchema])
  }

  test("header variants keep their distinct matchers, capture settings and defaults") {
    val steps = parse(
      """type="HEADER" name="A" match="a+" priority="7" message="bad" code="422"
        |captureHeader="X-Id" matchingRoles="staff admin&#160;user" isTenant="1"""".stripMargin,
      """type="HEADER_SINGLE" name="B" match="b"""",
      """type="HEADER_ANY" name="C" match="c" isTenant="true"""",
      """type="HEADERXSD" name="D" match="xs:date"""",
      """type="HEADERXSD_SINGLE" name="E" match="xs:int"""",
      """type="HEADERXSD_ANY" name="F" match="xs:string"""",
      """type="HEADER_ALL" name="G" match="xs:string xs:int" matchRegEx="[0-9]+"""",
      """type="HEADER_ALL" name="H" matchRegEx="h"""")
    val header = steps.head.asInstanceOf[Header]
    assert(header.priority == 7 && header.message.contains("bad") && header.code.contains(422))
    assert(header.captureHeader.contains("X-Id") && header.isTenant)
    assert(header.matchingRoles.contains(Set("staff", "admin user")))
    val single = steps(1).asInstanceOf[HeaderSingle]
    assert(single.priority == 1 && single.code.isEmpty && !single.isTenant)
    assert(steps(2).asInstanceOf[HeaderAny].isTenant)
    assert(steps(3).asInstanceOf[HeaderXSD].value.getLocalPart == "date")
    assert(steps(4).isInstanceOf[HeaderXSDSingle] && steps(5).isInstanceOf[HeaderXSDAny])
    val all = steps(6).asInstanceOf[HeaderAll]
    assert(all.valueTypes.get.map(_.getLocalPart) == List("string", "int"))
    assert(all.value.exists(_.matches("42")))
    assert(steps(7).asInstanceOf[HeaderAll].valueTypes.isEmpty)
  }

  test("XPath steps use the configured defaults and honor explicit versions") {
    val steps = parse(
      """type="XPATH" match="true()" captureHeader="X-User"""",
      """type="JSON_XPATH" match="true()" version="20" code="409"""",
      """type="ASSERT" match="true()"""",
      """type="CAPTURE_HEADER" name="X-Id" path="." version="20"""",
      """type="PUSH_XML_REP" name="body" path="." """,
      """type="PUSH_JSON_REP" name="body" path="." """)
    val xml = steps.head.asInstanceOf[XPath]
    assert(xml.version == new Config().xpathVersion && xml.captureHeader.contains("X-User"))
    val json = steps(1).asInstanceOf[JSONXPath]
    assert(json.version == 20 && json.code.contains(409))
    assert(steps(2).asInstanceOf[Assert].version == Config.RAX_ASSERT_XPATH_VERSION)
    assert(steps(3).asInstanceOf[CaptureHeader].version == 20)
    assert(steps(4).isInstanceOf[PushXML] && steps(5).isInstanceOf[PushJSON])
    intercept[SAXParseException](parse("""type="JSON_XPATH" match="[" """))
  }

  test("XSL failures preserve the first diagnostic and strip annotated status codes") {
    val capture = new TransformErrorCapture
    capture.warning(new TransformerException("C:422:Cinvalid input"))
    capture.fatalError(new TransformerException("termination"))
    capture.error(new TransformerException("second failure"))
    assert(capture.code.contains(422))
    assert(capture.error.exists(_.getMessage == "invalid input"))

    val fallback = new TransformErrorCapture
    fallback.error(new TransformerException("unannotated"))
    assert(fallback.code.contains(400))
    assert(fallback.error.exists(_.getMessage == "unannotated"))
  }
}
