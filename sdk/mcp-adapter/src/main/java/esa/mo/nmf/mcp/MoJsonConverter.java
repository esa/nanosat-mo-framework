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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import esa.mo.nmf.mcp.MoDataTypes.DataType;
import esa.mo.nmf.mcp.MoDataTypes.Field;
import esa.mo.nmf.mcp.MoDataTypes.Kind;
import esa.mo.nmf.mcp.MoDataTypes.TypeReference;
import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.TypeId;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeList;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.ElementList;
import org.ccsds.moims.mo.mal.structures.Enumeration;
import org.ccsds.moims.mo.mal.structures.FineTime;
import org.ccsds.moims.mo.mal.structures.HeterogeneousList;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.ULong;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.structures.URI;

/**
 * Converts the arguments of a tool from JSON, as an MCP client gives them, to
 * the data types of the MAL, and describes them in the JSON Schema of the tool:
 * <ul>
 * <li>An attribute is a JSON string, number or boolean. A time is a string in
 * the ISO 8601 format, or with the number that the answers show for it.</li>
 * <li>An enumeration is the name of its value.</li>
 * <li>A composite is an object with its fields. A field that may be NULL can be
 * left out.</li>
 * <li>A value of an abstract type is an object with the name of its concrete
 * {@code type} and its {@code value}. The name of an attribute is the one of the
 * {@code AttributeType} enumeration, such as STRING, as the definitions of the
 * parameters show it.</li>
 * <li>A list is an array.</li>
 * </ul>
 */
final class MoJsonConverter {

    private static final MoDataTypes TYPES = MoDataTypes.INSTANCE;

    /** The names of the attributes in the AttributeType enumeration, by their number. */
    private static final Map<Integer, String> ATTRIBUTE_NAMES = attributeNames();

    private static final String PROPERTY_TYPE = "type";
    private static final String PROPERTY_VALUE = "value";
    private static final String PROPERTY_DESCRIPTION = "description";

    private static final long NANOSECONDS_PER_SECOND = 1_000_000_000L;

    private MoJsonConverter() {
    }

    /**
     * Builds the JSON Schema of the arguments of an operation.
     *
     * @param fields The fields of the message that starts the operation.
     * @return The JSON Schema, of an object with a property per field.
     */
    static JsonObject schemaOf(List<Field> fields) {
        return objectSchema(fields);
    }

    /**
     * Converts the arguments of a tool call to the body of the message that
     * starts the operation.
     *
     * @param fields The fields of the message.
     * @param arguments The arguments by name, as parsed from the JSON.
     * @return The body, with NULL for each argument that was not given.
     * @throws IllegalArgumentException If an argument is missing, is not known,
     * or does not have the right type. The message says which one, and why.
     */
    static Object[] toBody(List<Field> fields, Map<String, Object> arguments) {
        Object[] body = toValues(fields, (arguments == null) ? Map.of() : arguments, "");
        for (int i = 0; i < body.length; i++) {
            body[i] = Attribute.javaType2Attribute(body[i]);
        }
        return body;
    }

    /** Returns the types that a value of an abstract type can have, by the name that is given with the value. */
    private static Map<String, DataType> namesOfTypes(TypeReference abstractType) {
        Map<String, DataType> types = new LinkedHashMap<>();
        for (DataType type : TYPES.concreteTypesOf(abstractType)) {
            String name = (type.kind() == Kind.ATTRIBUTE)
                    ? ATTRIBUTE_NAMES.get(type.typeId().getSFP()) : type.reference().name();
            if (name != null) {
                types.put(name, type);
            }
        }
        return types;
    }

    // -------------------------------------------------------------------------
    // JSON Schema
    // -------------------------------------------------------------------------
    private static JsonObject objectSchema(List<Field> fields) {
        JsonObject properties = new JsonObject();
        JsonArray required = new JsonArray();
        for (Field field : fields) {
            JsonObject schema = schemaOf(field.type());
            if (field.comment() != null && !field.comment().isBlank()) {
                String unit = (schema.has(PROPERTY_DESCRIPTION))
                        ? " " + schema.get(PROPERTY_DESCRIPTION).getAsString() : "";
                schema.addProperty(PROPERTY_DESCRIPTION, field.comment() + unit);
            }
            properties.add(field.name(), schema);
            if (!field.isNullable()) {
                required.add(field.name());
            }
        }
        JsonObject object = schemaOfType("object");
        object.add("properties", properties);
        object.add("required", required);
        object.addProperty("additionalProperties", false);
        return object;
    }

    private static JsonObject schemaOf(TypeReference type) {
        if (type.isList()) {
            JsonObject list = schemaOfType("array");
            list.add("items", schemaOf(type.entry()));
            return list;
        }
        DataType dataType = TYPES.find(type);
        switch (dataType.kind()) {
            case ATTRIBUTE:
                return attributeSchema(type.name());
            case ENUMERATION:
                return enumerationSchema(dataType.values().keySet());
            case COMPOSITE:
                return objectSchema(dataType.fields());
            default:
                return abstractSchema(type);
        }
    }

    private static JsonObject attributeSchema(String name) {
        switch (name) {
            case "Boolean":
                return schemaOfType("boolean");
            case "Float":
            case "Double":
                return schemaOfType("number");
            case "Duration":
                JsonObject duration = schemaOfType("number");
                duration.addProperty(PROPERTY_DESCRIPTION, "In seconds.");
                return duration;
            case "Octet":
            case "UOctet":
            case "Short":
            case "UShort":
            case "Integer":
            case "UInteger":
            case "Long":
            case "ULong":
                return schemaOfType("integer");
            case "Identifier":
            case "String":
            case "URI":
                return schemaOfType("string");
            case "Time":
            case "FineTime":
                JsonObject time = schemaOfType("string");
                time.addProperty("format", "date-time");
                return time;
            case "Blob":
                JsonObject blob = schemaOfType("string");
                blob.addProperty("contentEncoding", "base64");
                return blob;
            default:
                throw new IllegalArgumentException("The attribute " + name + " cannot be given as JSON");
        }
    }

    private static JsonObject enumerationSchema(Iterable<String> names) {
        JsonArray values = new JsonArray();
        for (String name : names) {
            values.add(name);
        }
        JsonObject enumeration = schemaOfType("string");
        enumeration.add("enum", values);
        return enumeration;
    }

    /**
     * Describes a value of an abstract type. The fields of each concrete type
     * are part of it, unless the value can have any type: there are too many.
     */
    private static JsonObject abstractSchema(TypeReference abstractType) {
        if (MoDataTypes.ATTRIBUTE.equals(abstractType)) {
            JsonObject type = enumerationSchema(namesOfTypes(abstractType).keySet());
            type.addProperty(PROPERTY_DESCRIPTION,
                    "The type of the value, such as the rawType in the definition of the parameter or argument.");
            return typedValueSchema(type, schemaOfType("string", "number", "boolean"), true);
        }
        if (MoDataTypes.ELEMENT.equals(abstractType)) {
            JsonObject type = schemaOfType("string");
            type.addProperty(PROPERTY_DESCRIPTION, "The name of the data type, such as ParameterValue. "
                    + "The service XML has the data types and their fields, see Directory_getAreaXML.");
            JsonObject value = schemaOfType("object", "string", "number", "boolean");
            value.addProperty(PROPERTY_DESCRIPTION, "The value, given like an argument of this type. "
                    + "A composite is an object with its fields.");
            return typedValueSchema(type, value, false);
        }
        JsonArray alternatives = new JsonArray();
        for (DataType type : TYPES.concreteTypesOf(abstractType)) {
            JsonObject value = objectSchema(type.fields());
            JsonObject alternative = typedValueSchema(enumerationSchema(List.of(type.reference().name())), value,
                    !value.getAsJsonArray("required").isEmpty());
            alternative.addProperty(PROPERTY_DESCRIPTION, type.comment());
            alternatives.add(alternative);
        }
        JsonObject schema = new JsonObject();
        schema.add("anyOf", alternatives);
        return schema;
    }

    private static JsonObject typedValueSchema(JsonObject type, JsonObject value, boolean isValueRequired) {
        JsonObject properties = new JsonObject();
        properties.add(PROPERTY_TYPE, type);
        properties.add(PROPERTY_VALUE, value);
        JsonArray required = new JsonArray();
        required.add(PROPERTY_TYPE);
        if (isValueRequired) {
            required.add(PROPERTY_VALUE);
        }
        JsonObject object = schemaOfType("object");
        object.add("properties", properties);
        object.add("required", required);
        object.addProperty("additionalProperties", false);
        return object;
    }

    private static JsonObject schemaOfType(String... types) {
        JsonObject schema = new JsonObject();
        if (types.length == 1) {
            schema.addProperty("type", types[0]);
        } else {
            JsonArray alternatives = new JsonArray();
            for (String type : types) {
                alternatives.add(type);
            }
            schema.add("type", alternatives);
        }
        return schema;
    }

    // -------------------------------------------------------------------------
    // Values
    // -------------------------------------------------------------------------
    /**
     * Checks that a JSON object has no property but those with the given names.
     * If one were ignored, a typing mistake in the name of an optional field,
     * such as the checksum of a package, would not be noticed.
     *
     * @param names The names of the properties that the object can have.
     * @param properties The properties of the object.
     * @param path The path to the object, for the message.
     * @throws IllegalArgumentException If another property is there.
     */
    static void checkNames(List<String> names, Map<?, ?> properties, String path) {
        for (Object property : properties.keySet()) {
            if (!names.contains(String.valueOf(property))) {
                throw new IllegalArgumentException("'" + path + property + "' is not known. "
                        + ((names.isEmpty()) ? "There are no fields." : "The fields are: " + String.join(", ", names)));
            }
        }
    }

    /** Converts the properties of a JSON object to the values of the fields, in the order of the fields. */
    private static Object[] toValues(List<Field> fields, Map<?, ?> properties, String path) {
        List<String> names = new ArrayList<>();
        for (Field field : fields) {
            names.add(field.name());
        }
        checkNames(names, properties, path);
        Object[] values = new Object[fields.size()];
        for (int i = 0; i < values.length; i++) {
            Field field = fields.get(i);
            values[i] = toValue(field.type(), properties.get(field.name()), path + field.name());
            if (values[i] == null && !field.isNullable()) {
                throw new IllegalArgumentException("'" + path + field.name() + "' is missing");
            }
        }
        return values;
    }

    /** Converts a JSON value to the object that the generated classes use for the type. */
    private static Object toValue(TypeReference type, Object json, String path) {
        if (json == null) {
            return null;
        }
        DataType dataType = TYPES.find(type);
        if (type.isList()) {
            return toList(type, dataType, json, path);
        }
        switch (dataType.kind()) {
            case ATTRIBUTE:
                return toAttribute(type.name(), json, path);
            case ENUMERATION:
                Integer value = dataType.values().get(String.valueOf(json));
                if (value == null) {
                    throw new IllegalArgumentException("'" + path + "' must be one of: "
                            + String.join(", ", dataType.values().keySet()));
                }
                return ((Enumeration) newElement(dataType.typeId())).fromValue(value);
            case COMPOSITE:
                return toComposite(dataType, json, path);
            default:
                return toTypedValue(type, json, path);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object toList(TypeReference type, DataType entryType, Object json, String path) {
        if (!(json instanceof List)) {
            throw new IllegalArgumentException("'" + path + "' must be an array");
        }
        ElementList<Object> list;
        if (entryType.kind() != Kind.ABSTRACT) {
            list = (ElementList<Object>) newElement(MoDataTypes.listOf(entryType));
        } else {
            // The generated classes have no list of their own for an abstract type
            list = (ElementList<Object>) (ElementList<?>) ((MoDataTypes.ATTRIBUTE.equals(type.entry()))
                    ? new AttributeList() : new HeterogeneousList());
        }
        for (Object entry : (List<?>) json) {
            String entryPath = path + "[" + list.size() + "]";
            if (entry == null) {
                throw new IllegalArgumentException("'" + entryPath + "' must not be null");
            }
            list.add(toValue(type.entry(), entry, entryPath));
        }
        return list;
    }

    private static Object toComposite(DataType type, Object json, String path) {
        Object[] values = toValues(type.fields(), objectAt(json, path), path + ".");
        for (Constructor<?> constructor : newElement(type.typeId()).getClass().getConstructors()) {
            // One constructor takes all fields, in the order of the XML
            if (constructor.getParameterCount() == values.length) {
                try {
                    return constructor.newInstance(values);
                } catch (ReflectiveOperationException ex) {
                    throw new IllegalStateException("The type " + type.reference() + " could not be created", ex);
                }
            }
        }
        throw new IllegalStateException("The class of " + type.reference() + " does not have the fields of its XML");
    }

    /** Converts a value of an abstract type, which is given with the name of its concrete type. */
    private static Object toTypedValue(TypeReference abstractType, Object json, String path) {
        Map<?, ?> properties = objectAt(json, path);
        checkNames(List.of(PROPERTY_TYPE, PROPERTY_VALUE), properties, path + ".");
        Map<String, DataType> types = namesOfTypes(abstractType);
        DataType type = types.get(String.valueOf(properties.get(PROPERTY_TYPE)));
        if (type == null) {
            throw new IllegalArgumentException("'" + path + "." + PROPERTY_TYPE + "' must be one of: "
                    + String.join(", ", types.keySet()));
        }
        Object value = properties.get(PROPERTY_VALUE);
        if (value == null && type.kind() == Kind.COMPOSITE) {
            value = Map.of(); // A composite may have no field that must be given
        }
        if (value == null) {
            throw new IllegalArgumentException("'" + path + "." + PROPERTY_VALUE + "' is missing");
        }
        return Attribute.javaType2Attribute(toValue(type.reference(), value, path + "." + PROPERTY_VALUE));
    }

    /** Converts a JSON value to an attribute, as the Java type that the generated classes use for it. */
    private static Object toAttribute(String name, Object json, String path) {
        if (json instanceof Map || json instanceof List) {
            throw new IllegalArgumentException("'" + path + "' must be a single value");
        }
        String text = String.valueOf(json);
        try {
            switch (name) {
                case "Boolean":
                    return toBoolean(text);
                case "Float":
                    return (float) toNumber(text, Float.MAX_VALUE);
                case "Double":
                    return toNumber(text, Double.MAX_VALUE);
                case "Duration":
                    return new Duration(toNumber(text, Double.MAX_VALUE));
                case "Octet":
                    return new BigDecimal(text).byteValueExact();
                case "UOctet":
                    return new UOctet(new BigDecimal(text).intValueExact());
                case "Short":
                    return new BigDecimal(text).shortValueExact();
                case "UShort":
                    return new UShort(new BigDecimal(text).intValueExact());
                case "Integer":
                    return new BigDecimal(text).intValueExact();
                case "UInteger":
                    return new UInteger(new BigDecimal(text).longValueExact());
                case "Long":
                    return new BigDecimal(text).longValueExact();
                case "ULong":
                    return new ULong(new BigDecimal(text).toBigIntegerExact());
                case "Identifier":
                    return new Identifier(text);
                case "String":
                    return text;
                case "URI":
                    return new URI(text);
                case "Time":
                    return toTime(text);
                case "FineTime":
                    return toFineTime(text);
                case "Blob":
                    return new Blob(Base64.getDecoder().decode(text));
                default:
                    throw new IllegalArgumentException("The attribute " + name + " cannot be given as JSON");
            }
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("'" + path + "' must be a number: " + text, ex);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("'" + path + "' does not fit in the type " + name + ": " + text, ex);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("'" + path + "' must be a time such as 2026-12-31T12:00:00Z: "
                    + text, ex);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("'" + path + "' is not valid: " + ex.getMessage(), ex);
        }
    }

    private static Boolean toBoolean(String text) {
        if (!"true".equals(text) && !"false".equals(text)) {
            throw new IllegalArgumentException("it must be true or false");
        }
        return Boolean.valueOf(text);
    }

    /** Reads a number, and refuses one that is too large for its type, as it would become infinite. */
    private static double toNumber(String text, double largest) {
        double value = Double.parseDouble(text);
        if (Math.abs(value) > largest) {
            throw new ArithmeticException("The number is too large");
        }
        return value;
    }

    /** Reads a time as the schema describes it, or in milliseconds since 1970, as the answers have it. */
    private static Time toTime(String text) {
        return new Time((isWholeNumber(text)) ? Long.parseLong(text) : Instant.parse(text).toEpochMilli());
    }

    /** Reads a time as the schema describes it, or in nanoseconds since 1970, as the answers have it. */
    private static FineTime toFineTime(String text) {
        if (isWholeNumber(text)) {
            return new FineTime(Long.parseLong(text));
        }
        Instant time = Instant.parse(text);
        return new FineTime(Math.addExact(
                Math.multiplyExact(time.getEpochSecond(), NANOSECONDS_PER_SECOND), time.getNano()));
    }

    private static Map<Integer, String> attributeNames() {
        DataType enumeration = TYPES.find(new TypeReference("MAL", "AttributeType", false));
        Map<Integer, String> names = new HashMap<>();
        enumeration.values().forEach((name, number) -> names.put(number, name));
        names.values().remove("OBJECTREF"); // It cannot be given as JSON
        return names;
    }

    private static boolean isWholeNumber(String text) {
        return text.matches("-?[0-9]+");
    }

    private static Map<?, ?> objectAt(Object json, String path) {
        if (!(json instanceof Map)) {
            throw new IllegalArgumentException("'" + path + "' must be an object");
        }
        return (Map<?, ?>) json;
    }

    private static Element newElement(TypeId typeId) {
        try {
            return MALContextFactory.getElementsRegistry().createElement(typeId.getTypeId());
        } catch (Exception ex) {
            throw new IllegalStateException("The type " + typeId + " is not registered", ex);
        }
    }
}
