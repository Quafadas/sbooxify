package sbooxify.core

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.{Document, Element}
import org.xml.sax.InputSource

/** Just enough XML, using only what the JVM and Android both ship. */
private[core] object Xml:

  def parse(xml: String): Document =
    DocumentBuilderFactory.newInstance.newDocumentBuilder.parse(InputSource(StringReader(xml)))

  def escape(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  extension (doc: Document)
    def elements(tag: String): List[Element] = nodes(doc.getElementsByTagName(tag))
    def text(tag: String): Option[String] =
      elements(tag).headOption.map(_.getTextContent.trim).filter(_.nonEmpty)

  extension (e: Element)
    def children(tag: String): List[Element] = nodes(e.getElementsByTagName(tag))

  private def nodes(list: org.w3c.dom.NodeList): List[Element] =
    List.tabulate(list.getLength)(list.item).collect { case e: Element => e }
