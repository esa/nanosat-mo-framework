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
import org.ccsds.moims.mo.mal.MALOperation;
import org.ccsds.moims.mo.mal.ServiceKey;
import org.ccsds.moims.mo.mal.TypeId;
import org.ccsds.moims.mo.mal.structures.File;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * The data types of the MO areas, and the types that their operations use, as
 * the service XML declares them. The generated classes cannot tell the names of
 * the fields of a composite, what each field is for, whether it may be NULL,
 * which types an abstract type stands for, and the types of the subscription
 * keys. An MCP client needs all of this to fill in the arguments of a tool.
 */
final class MoDataTypes {

    /** The abstract type of every data type. */
    static final TypeReference ELEMENT = new TypeReference("MAL", "Element", false);

    /** The abstract type of every attribute. */
    static final TypeReference ATTRIBUTE = new TypeReference("MAL", "Attribute", false);

    /** The messages of the XML that a consumer fills in. */
    private static final List<String> CONSUMER_MESSAGES
            = List.of("send", "submit", "request", "invoke", "progress", "subscriptionKeys");

    /** What every service XML on the classpath declares. It uses the constants above. */
    static final MoDataTypes INSTANCE = load();

    private final Map<TypeReference, DataType> byReference = new LinkedHashMap<>();
    private final Map<Long, DataType> byTypeId = new HashMap<>();
    private final Map<OperationReference, List<Field>> operations = new HashMap<>();

    /** What a data type is. No value has an abstract type, only one of the types that extend it. */
    enum Kind {
        ATTRIBUTE, ENUMERATION, COMPOSITE, ABSTRACT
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

        /** Returns the type of a list of this type. */
        TypeReference list() {
            return new TypeReference(area, name, true);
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
     * @param typeId the type id, or null for an abstract type
     * @param kind what the type is
     * @param parent the abstract type that this type extends, or null for the Element
     * @param fields the fields of a composite, in their order, and otherwise empty
     * @param values the values of an enumeration by name, and otherwise empty
     * @param comment what the type is for
     */
    record DataType(TypeReference reference, TypeId typeId, Kind kind, TypeReference parent,
            List<Field> fields, Map<String, Integer> values, String comment) {
    }

    /** The numbers that identify an operation. */
    private record OperationReference(int area, int version, int service, int operation) {
    }

    private MoDataTypes() {
    }

    private static MoDataTypes load() {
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
     * list, or null if the type is not known.
     */
    DataType find(TypeReference reference) {
        return byReference.get(reference.entry());
    }

    /** Returns the data type with the given id, or null if it is not known. */
    DataType find(TypeId typeId) {
        return byTypeId.get(typeId.getTypeId());
    }

    /** Returns the types that a value of an abstract type can have, in the order of the XML. */
    List<DataType> concreteTypesOf(TypeReference abstractType) {
        List<DataType> types = new ArrayList<>();
        for (DataType type : byReference.values()) {
            TypeReference parent = type.parent();
            while (parent != null && !parent.equals(abstractType)) {
                parent = find(parent).parent();
            }
            if (parent != null && type.kind() != Kind.ABSTRACT) {
                types.add(type);
            }
        }
        return types;
    }

    /**
     * Returns the fields of an operation that the consumer gives: the arguments,
     * or the subscription keys of a PUB-SUB operation. Null is returned if the
     * XML does not have the operation.
     */
    List<Field> fieldsOf(MALOperation op) {
        ServiceKey service = op.getServiceKey();
        return operations.get(new OperationReference(service.getAreaNumber().getValue(),
                service.getAreaVersion().getValue(), service.getServiceNumber().getValue(),
                op.getNumber().getValue()));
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
                addOperations(area, service);
            }
        }
    }

    private void addDataTypes(Element area, Element parent, int serviceNumber) {
        for (Element dataTypes : children(parent, "dataTypes")) {
            for (Element type : children(dataTypes, "fundamental")) {
                add(area, serviceNumber, type, Kind.ABSTRACT, null);
            }
            for (Element type : children(dataTypes, "attribute")) {
                add(area, serviceNumber, type, Kind.ATTRIBUTE, ATTRIBUTE);
            }
            for (Element type : children(dataTypes, "enumeration")) {
                add(area, serviceNumber, type, Kind.ENUMERATION, ELEMENT);
            }
            for (Element type : children(dataTypes, "composite")) {
                // A composite without a number is abstract
                boolean isAbstract = type.getAttribute("shortFormPart").isEmpty();
                add(area, serviceNumber, type, (isAbstract) ? Kind.ABSTRACT : Kind.COMPOSITE, null);
            }
        }
    }

    /** Adds a data type, with the parent to use if the XML does not name the type that it extends. */
    private void add(Element area, int serviceNumber, Element xml, Kind kind, TypeReference defaultParent) {
        TypeReference reference = new TypeReference(area.getAttribute("name"), xml.getAttribute("name"), false);
        TypeId typeId = (kind == Kind.ABSTRACT) ? null : new TypeId(numberOf(area, "number"),
                numberOf(area, "version"), serviceNumber, numberOf(xml, "shortFormPart"));
        List<Element> extended = children(xml, "extends");
        TypeReference parent = (extended.isEmpty()) ? defaultParent : typeOf(extended.get(0));
        Map<String, Integer> values = new LinkedHashMap<>();
        for (Element item : children(xml, "item")) {
            values.put(item.getAttribute("value"), numberOf(item, "nvalue"));
        }

        DataType type = new DataType(reference, typeId, kind, parent, fieldsIn(xml), values,
                xml.getAttribute("comment"));
        byReference.put(reference, type);
        if (typeId != null) {
            byTypeId.put(typeId.getTypeId(), type);
        }
    }

    private void addOperations(Element area, Element service) {
        for (Element capabilitySet : children(service, "capabilitySet")) {
            for (Element operation : children(capabilitySet, null)) {
                List<Field> fields = new ArrayList<>();
                for (Element messages : children(operation, "messages")) {
                    for (String message : CONSUMER_MESSAGES) {
                        for (Element xml : children(messages, message)) {
                            fields.addAll(fieldsIn(xml));
                        }
                    }
                }
                operations.put(new OperationReference(numberOf(area, "number"), numberOf(area, "version"),
                        numberOf(service, "number"), numberOf(operation, "number")), fields);
            }
        }
    }

    /** Returns the fields of a composite or of a message. */
    private static List<Field> fieldsIn(Element xml) {
        List<Field> fields = new ArrayList<>();
        for (Element field : children(xml, "field")) {
            fields.add(new Field(field.getAttribute("name"), typeOf(field),
                    // A field may be NULL unless the XML says that it cannot
                    !"false".equals(field.getAttribute("canBeNull")),
                    field.getAttribute("comment")));
        }
        return fields;
    }

    /** Returns the type that an element of the XML refers to. */
    private static TypeReference typeOf(Element xml) {
        Element type = children(xml, "type").get(0);
        return new TypeReference(type.getAttribute("area"), type.getAttribute("name"),
                Boolean.parseBoolean(type.getAttribute("list")));
    }

    private static int numberOf(Element element, String attribute) {
        return Integer.parseInt(element.getAttribute(attribute));
    }

    /** Returns the elements directly below another one that have the given name, or all if it is null. */
    private static List<Element> children(Element parent, String name) {
        List<Element> elements = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element && (name == null || name.equals(node.getLocalName()))) {
                elements.add((Element) node);
            }
        }
        return elements;
    }
}
