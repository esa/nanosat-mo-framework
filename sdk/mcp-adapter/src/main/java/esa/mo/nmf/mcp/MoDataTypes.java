/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ----------------------------------------------------------------------------
 */
package esa.mo.nmf.mcp;

import esa.mo.com.impl.provider.AreaXMLExtractor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.ccsds.moims.mo.mal.TypeId;
import org.ccsds.moims.mo.mal.structures.File;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * The data types of the MO areas, as the service XML declares them. The
 * generated classes cannot tell the names of the fields of a composite, what
 * each field is for, and whether it may be NULL. An MCP client needs all three
 * to fill in the arguments of a tool.
 *
 * <p>
 * The abstract types are not here, as no value has such a type.
 */
final class MoDataTypes {

    private static final String AREA_MAL = "MAL";

    private final Map<TypeReference, DataType> byReference = new HashMap<>();
    private final Map<Long, DataType> byTypeId = new HashMap<>();

    /** What a data type is. */
    enum Kind {
        ATTRIBUTE, ENUMERATION, COMPOSITE
    }

    /**
     * A data type, or a list of it, as a field refers to it.
     *
     * @param area the name of the area of the type
     * @param name the name of the type
     * @param isList true for a list of the type
     */
    record TypeReference(String area, String name, boolean isList) {

        /** Returns the type of an entry of this list. */
        TypeReference entry() {
            return new TypeReference(area, name, false);
        }

        /** Whether the value can be any attribute, so that its type is part of the value. */
        boolean isAnyAttribute() {
            return !isList && AREA_MAL.equals(area) && "Attribute".equals(name);
        }

        @Override
        public String toString() {
            return (isList) ? "List<" + area + "::" + name + ">" : area + "::" + name;
        }
    }

    /**
     * A field of a composite, or of a message.
     *
     * @param name the name of the field
     * @param type the type of the field
     * @param isNullable whether the field may be NULL
     * @param comment what the field is for
     */
    record Field(String name, TypeReference type, boolean isNullable, String comment) {
    }

    /**
     * A data type.
     *
     * @param reference the area and the name of the type
     * @param typeId the type id
     * @param kind what the type is
     * @param fields the fields of a composite, in their order, and otherwise empty
     * @param values the values of an enumeration by name, and otherwise empty
     */
    record DataType(TypeReference reference, TypeId typeId, Kind kind, List<Field> fields,
            Map<String, Integer> values) {
    }

    private MoDataTypes() {
    }

    /**
     * Reads the data types of every service XML on the classpath.
     *
     * @return the data types
     * @throws IllegalStateException if the service XML cannot be read
     */
    static MoDataTypes load() {
        MoDataTypes types = new MoDataTypes();
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            for (File file : AreaXMLExtractor.loadAreaXML("*")) {
                byte[] xml = file.getContent().getValue();
                types.addAreas(builder.parse(new ByteArrayInputStream(xml)).getDocumentElement());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("The service XML could not be read", ex);
        } catch (SAXException ex) {
            throw new IllegalStateException("The service XML is not valid", ex);
        } catch (ParserConfigurationException ex) {
            throw new IllegalStateException("There is no parser for the service XML", ex);
        }
        return types;
    }

    /**
     * Returns the data type of a reference, without regard to whether it is a
     * list, or null if the type is abstract or not known.
     */
    DataType find(TypeReference reference) {
        return byReference.get(reference.entry());
    }

    /**
     * Returns the reference to the type with the given id, or null if the type
     * is abstract or not known.
     */
    TypeReference referenceTo(Long typeId) {
        if (typeId == null) {
            return null;
        }
        TypeId id = new TypeId(typeId);
        DataType type = byTypeId.get((id.isList()) ? id.generateTypeIdPositive().getTypeId() : typeId);
        if (type == null) {
            return null;
        }
        return new TypeReference(type.reference().area(), type.reference().name(), id.isList());
    }

    /** Returns the type id of the list of a data type. */
    static TypeId listOf(DataType type) {
        TypeId id = type.typeId();
        return new TypeId(id.getAreaNumber(), id.getAreaVersion(), id.getServiceNumber(), -id.getSFP());
    }

    private void addAreas(Element specification) {
        for (Element area : children(specification, "area")) {
            addDataTypes(area, area, 0);
            for (Element service : children(area, "service")) {
                addDataTypes(area, service, numberOf(service, "number"));
            }
        }
    }

    private void addDataTypes(Element area, Element parent, int serviceNumber) {
        for (Element dataTypes : children(parent, "dataTypes")) {
            for (Element type : children(dataTypes, "attribute")) {
                add(area, serviceNumber, type, Kind.ATTRIBUTE);
            }
            for (Element type : children(dataTypes, "enumeration")) {
                add(area, serviceNumber, type, Kind.ENUMERATION);
            }
            for (Element type : children(dataTypes, "composite")) {
                add(area, serviceNumber, type, Kind.COMPOSITE);
            }
        }
    }

    private void add(Element area, int serviceNumber, Element xml, Kind kind) {
        if (xml.getAttribute("shortFormPart").isEmpty()) {
            return; // An abstract type
        }
        TypeReference reference = new TypeReference(area.getAttribute("name"), xml.getAttribute("name"), false);
        TypeId typeId = new TypeId(numberOf(area, "number"), numberOf(area, "version"), serviceNumber,
                numberOf(xml, "shortFormPart"));

        List<Field> fields = new ArrayList<>();
        for (Element field : children(xml, "field")) {
            Element type = children(field, "type").get(0);
            fields.add(new Field(field.getAttribute("name"),
                    new TypeReference(type.getAttribute("area"), type.getAttribute("name"),
                            Boolean.parseBoolean(type.getAttribute("list"))),
                    // A field may be NULL unless the XML says that it cannot
                    !"false".equals(field.getAttribute("canBeNull")),
                    field.getAttribute("comment")));
        }
        Map<String, Integer> values = new LinkedHashMap<>();
        for (Element item : children(xml, "item")) {
            values.put(item.getAttribute("value"), numberOf(item, "nvalue"));
        }

        DataType type = new DataType(reference, typeId, kind, fields, values);
        byReference.put(reference, type);
        byTypeId.put(typeId.getTypeId(), type);
    }

    private static int numberOf(Element element, String attribute) {
        return Integer.parseInt(element.getAttribute(attribute));
    }

    /** Returns the elements directly below another one that have the given name. */
    private static List<Element> children(Element parent, String name) {
        List<Element> elements = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element && name.equals(node.getLocalName())) {
                elements.add((Element) node);
            }
        }
        return elements;
    }
}
