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

import java.net.URL
import javax.xml.XMLConstants.W3C_XML_SCHEMA_NS_URI
import javax.xml.namespace.QName
import javax.xml.transform.{Source, Templates, TransformerFactory}
import javax.xml.transform.dom.{DOMResult, DOMSource}
import javax.xml.transform.sax.{SAXSource, SAXTransformerFactory, TransformerHandler}
import javax.xml.transform.stream.StreamSource
import javax.xml.validation.{Schema, SchemaFactory}

import com.fasterxml.jackson.databind.JsonNode
import com.github.fge.jsonschema.main.JsonSchemaFactory
import com.github.fge.jsonschema.core.report.{ListReportProvider, LogLevel}
import com.rackspace.com.papi.components.checker.Config
import com.rackspace.com.papi.components.checker.step.base.{ConnectedStep, Step}
import com.rackspace.com.papi.components.checker.step.startend._
import com.rackspace.com.papi.components.checker.util.{ImmutableNamespaceContext, JSONConverter, XPathExpressionPool}
import net.sf.saxon.TransformerFactoryImpl
import org.xml.sax.{Attributes, ContentHandler, InputSource, Locator, SAXParseException}

import scala.collection.mutable.{ArrayBuffer, HashMap, Map}


/**
 * The StepHandler assumes it is receiving content that is valid
 *  according to the checker schema.  Please ensure that a validation
 * stage occurs before the handler is called.
 * <p>
 * The StepHandler is also <b>not</b> thread safe.
 */
class StepHandler(var contentHandler : ContentHandler, val config : Config) extends ContentHandler {
  private val steps = new HashMap[String, Step]
  private val pendingLinks = ArrayBuffer.empty[(Array[Step], Array[String])]
  //
  // The start step
  //
  private[this] var start : Step = null
  //
  // The prefix mappings
  //
  private[this] val prefixes : Map[String, String] = new HashMap[String, String]
  //
  // In the first phase we process grammars, when this is false we're
  // processing steps.
  //
  private[this] var processGrammar : Boolean = true
  //
  // A list of XML source
  //
  private[this] val grammarSources : ArrayBuffer[Source] = new ArrayBuffer[Source]
  //
  // JSON Schema factory
  //
  private[this] val jsonSchemaFactory = JsonSchemaFactory.newBuilder.setReportProvider(new ListReportProvider(LogLevel.WARNING, LogLevel.ERROR)).freeze
  //
  // JSON Schema grammar
  //
  private[this] var jsonGrammar : JsonNode = null
  //
  // JSON Schema buffer
  //
  private val jsonBuffer = new StringBuilder()
  //
  // Should we be processing the JSON buffer
  //
  private[this] var processJSONBuffer : Boolean = false

  //
  // Our schema factory...
  //
  private[this] val schemaFactory = {
    var sf : SchemaFactory = null

    config.xsdEngine match {

      //
      //  Enable CTA full XPath2.0 checking in XSD 1.1
      //
      case "Xerces"  => {
        sf = SchemaFactory.newInstance("http://www.w3.org/XML/XMLSchema/v1.1", "org.apache.xerces.jaxp.validation.XMLSchema11Factory", this.getClass.getClassLoader)
        sf.setFeature ("http://apache.org/xml/features/validation/cta-full-xpath-checking", true)
      }

      //
      //  Enable Schema 1.1 support
      //
      case "SaxonEE" => {
        sf = SchemaFactory.newInstance("http://www.w3.org/XML/XMLSchema/v1.1",
          "com.saxonica.ee.jaxp.SchemaFactoryImpl", getClass.getClassLoader)
        sf.setProperty("http://saxon.sf.net/feature/xsd-version","1.1")
        if (config.disableSaxonByteCodeGen) {
          sf.setProperty("http://saxon.sf.net/feature/generateByteCode", false)
        }
      }
    }

    sf
  }

  // Xalan only supports XSLT 1.0. Use Saxon HE for 2.0 unless EE was requested.
  private[this] val transformFactoryXSL2: TransformerFactory = {
    val name = config.xslEngine match {
      case "SaxonEE" => "com.saxonica.config.EnterpriseTransformerFactory"
      case _ => "net.sf.saxon.TransformerFactoryImpl"
    }
    val loader = getClass.getClassLoader
    val factory = TransformerFactory.newInstance(name, loader).asInstanceOf[TransformerFactoryImpl]
    factory.getConfiguration.getDynamicLoader.setClassLoader(loader)
    factory
  }

  //
  //  XSL schema factory
  //
  private[this] val transformFactoryXSL1 : TransformerFactory = {
    config.xslEngine match  {

      case "Xalan" => TransformerFactory.newInstance("org.apache.xalan.processor.TransformerFactoryImpl", this.getClass.getClassLoader)
      case "XalanC" => TransformerFactory.newInstance("org.apache.xalan.xsltc.trax.TransformerFactoryImpl", this.getClass.getClassLoader)
      case _ => transformFactoryXSL2
    }
  }

  private var schema: Schema = null
  private lazy val builtInSchema = schemaFactory.newSchema(getClass.getResource("/xsd/blank.xsd"))

  private def schemaFor(types: QName*): Schema = {
    if (schema != null) schema
    else if (types.forall(_.getNamespaceURI == W3C_XML_SCHEMA_NS_URI)) builtInSchema
    else throw new SAXParseException("No schema available.", locator)
  }

  //
  //  The document locator...
  //
  private[this] var locator : Locator = null

  //
  //  Saxon transformer factory, schemahandler and result...this is
  //  used to capture inline schema and inline XSL.
  //
  private[this] val saxTransformerFactory : SAXTransformerFactory =
    TransformerFactory.newInstance("net.sf.saxon.TransformerFactoryImpl", this.getClass.getClassLoader).asInstanceOf[SAXTransformerFactory]

  private[this] var currentSchemaHandler : TransformerHandler = null
  private[this] var currentSchemaResult  : DOMResult = null

  private[this] var currentXSLHandler : TransformerHandler = null
  private[this] var currentXSLResult  : DOMResult = null

  //
  //  The last XSL step processed, we may need to fill in the
  //  stylesheet.
  //
  private[this] var lastXSL : XSL = null
  private[this] var lastXSLVersion : String = null

  def this() = this( null, new Config() )

  private final val CheckerNamespace = "http://www.rackspace.com/repose/wadl/checker"
  private final val XslNamespace = "http://www.w3.org/1999/XSL/Transform"

  // The optional downstream handler sees the whole document. Each inline
  // schema or stylesheet has a separate handler for just its subtree.
  private def forward(send: ContentHandler => Unit): Unit = {
    if (contentHandler != null) send(contentHandler)
    if (currentSchemaHandler != null) send(currentSchemaHandler)
    if (currentXSLHandler != null) send(currentXSLHandler)
  }

  override def startElement(uri: String, localName: String, qname: String, atts: Attributes): Unit = {
    (uri, localName) match {
      case (CheckerNamespace, "step") =>
        if (processGrammar) setupGrammar
        val step = new StepBuilder(atts).build()
        steps(step.id) = step
      case (CheckerNamespace, "grammar") => addGrammar(atts)
      case (W3C_XML_SCHEMA_NS_URI, "schema") if currentSchemaHandler == null =>
        currentSchemaResult = new DOMResult()
        currentSchemaHandler = inlineHandler(currentSchemaResult)
      case (XslNamespace, "transform" | "stylesheet") if currentXSLHandler == null =>
        currentXSLResult = new DOMResult()
        currentXSLHandler = inlineHandler(currentXSLResult)
      case _ =>
    }
    forward(_.startElement(uri, localName, qname, atts))
  }

  override def endElement(uri: String, localName: String, qname: String): Unit = {
    (uri, localName) match {
      case (CheckerNamespace, "step") if lastXSL != null => closeXSLTStep
      case (CheckerNamespace, "grammar") => endGrammar
      case (W3C_XML_SCHEMA_NS_URI, "schema") if currentSchemaHandler != null =>
        currentSchemaHandler.endDocument()
        currentSchemaHandler = null
        grammarSources += new DOMSource(currentSchemaResult.getNode)
        currentSchemaResult = null
      case (XslNamespace, "transform" | "stylesheet") if currentXSLHandler != null =>
        currentXSLHandler.endDocument()
        currentXSLHandler = null
        // The enclosing step compiles currentXSLResult when it closes.
      case _ =>
    }
    forward(_.endElement(uri, localName, qname))
  }

  private def inlineHandler(result: DOMResult): TransformerHandler = {
    val handler = saxTransformerFactory.newTransformerHandler()
    handler.setResult(result)
    handler.startDocument()
    handler.setDocumentLocator(locator)
    prefixes.foreach { case (prefix, uri) => handler.startPrefixMapping(prefix, uri) }
    handler
  }

  override def endDocument(): Unit = {
    pendingLinks.foreach { case (edges, targets) =>
      targets.indices.foreach(i => edges(i) = steps(targets(i)))
    }
    pendingLinks.clear()
    if (contentHandler != null) {
      contentHandler.endDocument()
    }
  }

  //
  //  Returns the start step after the document has been parsed.
  //
  def step: Step = start

  private[this] def addGrammar(atts : Attributes) : Unit = {
    val href = atts.getValue("href")

    atts.getValue("type") match {
      //
      // match null here for compatibility with older versions
      // that didn't specify a type...
      //
      case "W3C_XML" | null => {
        if (href != null) {
          grammarSources += new SAXSource(new InputSource(href))
        }
      }
      case "SCHEMA_JSON" => {
        if (href != null) {
          jsonGrammar = JSONConverter.reader.readValue[JsonNode](new URL(href))
        } else {
          processJSONBuffer = true
        }
      }
    }
  }

  private def endGrammar: Unit = {
    if (processJSONBuffer) {
      jsonGrammar = JSONConverter.reader.readValue[JsonNode](jsonBuffer.toString)
      jsonBuffer.setLength(0)
      processJSONBuffer = false
    }
  }

  //
  //  Process the grammar to generate a schema.
  //
  private[this] def setupGrammar : Unit = {
    if (grammarSources.length != 0) {
      schema = schemaFactory.newSchema(grammarSources.toArray)
    }
    processGrammar = false
  }

  // SAX reuses the Attributes object. Read it only while processing this step.
  private final class StepBuilder(atts: Attributes) {
    private val kind = atts.getValue("type")
    private val id = atts.getValue("id")
    private val label = atts.getValue("label")
    private val name = atts.getValue("name")
    private val pattern = atts.getValue("match")

    private def priority: Long = Option(atts.getValue("priority")).fold(1L)(_.toLong)
    private def message = Option(atts.getValue("message"))
    private def code = Option(atts.getValue("code")).map(_.toInt)
    private def captureHeader = Option(atts.getValue("captureHeader"))
    private def isTenant: Boolean = atts.getValue("isTenant") match {
      case "true" | "1" => true
      case _ => false
    }

    private def matchingRoles: Option[Set[String]] =
      Option(atts.getValue("matchingRoles")).map(_.split(" ").iterator.map(_.replace('\u00A0', ' ')).toSet)

    def build(): Step = kind match {
      case "ACCEPT" => new Accept(id, label, priority)
      case "CONTENT_FAIL" => new ContentFail(id, label, priority)
      case "REQ_TYPE_FAIL" => new ReqTypeFail(id, label, atts.getValue("notMatch").r, priority)
      case "METHOD_FAIL" => Option(atts.getValue("notMatch")) match {
        case Some(regex) => new MethodFailMatch(id, label, regex.r, priority)
        case None => new MethodFail(id, label, priority)
      }
      case "URL_FAIL" => urlFailure()
      case _ =>
        // Forward references are resolved by endDocument, in the declared order.
        val targets = Option(atts.getValue("next")).getOrElse {
          throw new SAXParseException(s"Missing next attribute on $kind step $id", locator)
        }.split(" ")
        val edges = new Array[Step](targets.length)
        val step = connected(edges)
        pendingLinks += ((edges, targets))
        step
    }

    private def urlFailure(): Step = {
      val regex = Option(atts.getValue("notMatch")).map(_.r)
      val types = Option(atts.getValue("notTypes")).map(_.split(" ").map(qname))
      (regex, types) match {
        case (None, None) => new URLFail(id, label, priority)
        case (Some(r), None) => new URLFailMatch(id, label, r, priority)
        case (None, Some(q)) => new URLFailXSD(id, label, q, schemaFor(q*), priority)
        case (Some(r), Some(q)) => new URLFailXSDMatch(id, label, r, q, schemaFor(q*), priority)
      }
    }

    private def connected(edges: Array[Step]): ConnectedStep = kind match {
      case "START" =>
        val root = new Start(id, label, edges)
        start = root
        root
      case "URL" => new URI(id, label, Option(name), pattern.r, captureHeader, isTenant, edges)
      case "URLXSD" =>
        val qn = qname(pattern)
        new URIXSD(id, label, Option(name), qn, schemaFor(qn), captureHeader, isTenant, edges)
      case "METHOD" => new Method(id, label, pattern.r, edges)
      case "REQ_TYPE" => new ReqType(id, label, pattern.r, edges)
      case "WELL_XML" => new WellFormedXML(id, label, priority, edges)
      case "WELL_JSON" => new WellFormedJSON(id, label, priority, edges)
      case "XSD" =>
        val transform = Option(atts.getValue("transform")).fold(config.doXSDGrammarTransform)(_.toBoolean)
        new XSD(id, label, schema, transform, priority, edges)
      case "JSON_SCHEMA" => new JSONSchema(id, label, jsonSchemaFactory.getJsonSchema(jsonGrammar), priority, edges)
      case "XSL" => stylesheet(edges)
      case "XPATH" | "JSON_XPATH" => xpath(edges)
      case "ASSERT" | "CAPTURE_HEADER" | "PUSH_XML_REP" | "PUSH_JSON_REP" => expression(edges)
      case "POP_REP" => new PopRep(id, label, edges)
      case "SET_HEADER" => new SetHeader(id, label, name, atts.getValue("value"), edges)
      case "SET_HEADER_ALWAYS" => new SetHeaderAlways(id, label, name, atts.getValue("value"), edges)
      case "HEADER" | "HEADER_SINGLE" | "HEADER_ANY" | "HEADER_ALL" |
           "HEADERXSD" | "HEADERXSD_SINGLE" | "HEADERXSD_ANY" => header(edges)
      case _ => throw new SAXParseException(s"Unknown checker step $kind", locator)
    }

    private def header(edges: Array[Step]): ConnectedStep = kind match {
      case "HEADER" =>
        new Header(id, label, name, pattern.r, message, code, captureHeader, matchingRoles, isTenant, priority, edges)
      case "HEADER_SINGLE" =>
        new HeaderSingle(id, label, name, pattern.r, message, code, captureHeader, isTenant, priority, edges)
      case "HEADER_ANY" =>
        new HeaderAny(id, label, name, pattern.r, message, code, captureHeader, matchingRoles, isTenant, priority, edges)
      case "HEADER_ALL" =>
        val types = Option(pattern).map(_.split(" ").toList.map(qname))
        val regex = Option(atts.getValue("matchRegEx")).map(_.r)
        new HeaderAll(id, label, name, types, types.map(q => schemaFor(q.head)), regex,
          message, code, captureHeader, matchingRoles, isTenant, priority, edges)
      case "HEADERXSD" =>
        val qn = qname(pattern)
        new HeaderXSD(id, label, name, qn, schemaFor(qn), message, code, captureHeader, matchingRoles, isTenant, priority, edges)
      case "HEADERXSD_SINGLE" =>
        val qn = qname(pattern)
        new HeaderXSDSingle(id, label, name, qn, schemaFor(qn), message, code, captureHeader, isTenant, priority, edges)
      case "HEADERXSD_ANY" =>
        val qn = qname(pattern)
        new HeaderXSDAny(id, label, name, qn, schemaFor(qn), message, code, captureHeader, matchingRoles, isTenant, priority, edges)
    }

    private def checkXPath(description: String)(compile: => Unit): Unit = {
      try compile
      catch {
        case e: SAXParseException => throw e
        case e: Exception => throw new SAXParseException(s"Error while compiling $description: ${e.getMessage}", locator, e)
      }
    }

    private def xpath(edges: Array[Step]): ConnectedStep = {
      val context = ImmutableNamespaceContext(prefixes)
      val version = Option(atts.getValue("version")).fold(config.xpathVersion)(_.toInt)
      checkXPath("XPath expression") {
        val compiled = XPathExpressionPool.borrowExpression(pattern, context, version)
        XPathExpressionPool.returnExpression(pattern, context, version, compiled)
      }
      if (kind == "JSON_XPATH")
        new JSONXPath(id, label, Option(name), pattern, message, code, context, version, captureHeader, isTenant, priority, edges)
      else
        new XPath(id, label, Option(name), pattern, message, code, context, version, captureHeader, isTenant, priority, edges)
    }

    private def expression(edges: Array[Step]): ConnectedStep = {
      val context = ImmutableNamespaceContext(prefixes)
      val version = Option(atts.getValue("version")).fold(Config.RAX_ASSERT_XPATH_VERSION)(_.toInt)
      val path = if (kind == "ASSERT") pattern else atts.getValue("path")
      val description = kind match {
        case "ASSERT" => "assert"
        case "CAPTURE_HEADER" => "capture header"
        case _ => "rax:representation"
      }
      checkXPath(s"$description XPath expression") {
        XPathStepUtil.parseXPath(path, context, version)
      }
      kind match {
        case "ASSERT" => new Assert(id, label, path, message, code, context, version, priority, edges)
        case "CAPTURE_HEADER" => new CaptureHeader(id, label, name, path, context, version, matchingRoles, isTenant, edges)
        case "PUSH_XML_REP" => new PushXML(id, label, name, path, context, version, priority, edges)
        case "PUSH_JSON_REP" => new PushJSON(id, label, name, path, context, version, priority, edges)
      }
    }

    private def stylesheet(edges: Array[Step]): XSL = {
      val version = atts.getValue("version")
      try {
        val templates = Option(atts.getValue("href")).map { href =>
          compileStylesheet(version, new StreamSource(href))
        }
        val xsl = new XSL(id, label, templates.orNull, priority, edges)
        if (templates.isEmpty) {
          lastXSL = xsl
          lastXSLVersion = version
        }
        xsl
      } catch {
        case e: Exception => throw new SAXParseException("Error while parsing XSLT", locator, e)
      }
    }
  }

  private def compileStylesheet(version: String, source: Source): Templates = version match {
    case "1" => transformFactoryXSL1.newTemplates(source)
    case "2" | "3" => transformFactoryXSL2.newTemplates(source)
    case _ => throw new IllegalArgumentException(s"Unsupported XSLT version $version")
  }

  private def closeXSLTStep: Unit = {
    try {
      val templates = compileStylesheet(lastXSLVersion, new DOMSource(currentXSLResult.getNode))
      steps(lastXSL.id) = new XSL(lastXSL.id, lastXSL.label, templates, lastXSL.priority, lastXSL.next)
    } catch {
      case e : Exception => throw new SAXParseException("Error while parsing XSLT", locator, e)
    } finally {
      lastXSL = null
      lastXSLVersion = null
      currentXSLResult = null
    }
  }

  private[this] def qname(_match : String)  : QName = {
    if (_match.contains(":")) {
      val qname = _match.split(":")
      new QName(prefixes(qname(0)), qname(1), qname(0))
    } else {
      new QName(prefixes(""), _match)
    }
  }

  //
  //  Other content handler methods
  //
  override def characters(ch: Array[Char], start: Int, length: Int): Unit = {
    forward(_.characters(ch, start, length))
    if (processJSONBuffer) jsonBuffer.appendAll(ch, start, length)
  }

  override def startPrefixMapping(prefix: String, uri: String): Unit = {
    prefixes(prefix) = uri
    forward(_.startPrefixMapping(prefix, uri))
  }

  override def endPrefixMapping(prefix: String): Unit = {
    prefixes -= prefix
    forward(_.endPrefixMapping(prefix))
  }

  override def ignorableWhitespace(ch: Array[Char], start: Int, length: Int): Unit =
    forward(_.ignorableWhitespace(ch, start, length))

  override def processingInstruction(target: String, data: String): Unit =
    forward(_.processingInstruction(target, data))

  override def setDocumentLocator(locator: Locator): Unit = {
    this.locator = locator
    forward(_.setDocumentLocator(locator))
  }

  override def skippedEntity(name: String): Unit = forward(_.skippedEntity(name))

  override def startDocument(): Unit = {
    if (contentHandler != null) contentHandler.startDocument()
  }
}
