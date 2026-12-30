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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import esa.mo.nmf.NMFConsumer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.ccsds.moims.mo.com.COMHelper;
import org.ccsds.moims.mo.mal.MALArea;
import org.ccsds.moims.mo.mal.MALOperation;
import org.ccsds.moims.mo.mal.MALPubSubOperation;
import org.ccsds.moims.mo.mal.OperationField;
import org.ccsds.moims.mo.mal.ServiceInfo;
import org.ccsds.moims.mo.mal.TypeId;
import org.ccsds.moims.mo.mal.encoding.MALElementOutputStream;
import org.ccsds.moims.mo.mal.encoding.MALElementStreamFactory;
import org.ccsds.moims.mo.mal.structures.Attribute;
import org.ccsds.moims.mo.mal.structures.AttributeType;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Duration;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.FineTime;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.StringList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UInteger;
import org.ccsds.moims.mo.mal.structures.ULong;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.ccsds.moims.mo.mal.structures.URI;
import org.ccsds.moims.mo.mal.structures.Union;
import org.ccsds.moims.mo.mc.MCHelper;
import org.ccsds.moims.mo.mc.action.ActionServiceInfo;
import org.ccsds.moims.mo.mc.structures.AttributeValue;
import org.ccsds.moims.mo.mc.structures.AttributeValueList;
import org.ccsds.moims.mo.mc.structures.ExecutionRequest;
import org.ccsds.moims.mo.platform.PlatformHelper;
import org.ccsds.moims.mo.sm.SMHelper;
import org.ccsds.moims.mo.sm.packagemanagement.PackageManagementServiceInfo;
import org.ccsds.moims.mo.sm.structures.PackageApproval;
import org.ccsds.moims.mo.sm.structures.PackageApprovalList;
import org.ccsds.moims.mo.sm.structures.PackageType;
import org.ccsds.moims.mo.sm.structures.PackageTypeList;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * The {@link MoJsonConverter} describes the arguments of an operation in a JSON
 * Schema, and converts the arguments of a tool call to the types of the MAL. An
 * argument never gets another type than the one of the operation, and is never
 * lost without an error.
 */
public class MoJsonConverterTest {

    private static final Gson GSON = new Gson();

    /** What stays out: these operations take an abstract type. */
    private static final Set<String> NOT_SUPPORTED = Set.of("Archive_query", "Archive_count",
            "Archive_store", "Archive_update", "AutonomousADCS_setDesiredAttitude");

    @BeforeClass
    public static void registerTheAreas() {
        NMFConsumer.initHelpers();
    }

    @Test
    public void eachAttributeIsConvertedToItsOwnType() {
        Map<Integer, Object[]> values = new LinkedHashMap<>();
        values.put(Attribute._BLOB_TYPE_SHORT_FORM, new Object[]{"AQID", new Blob(new byte[]{1, 2, 3})});
        values.put(Attribute._BOOLEAN_TYPE_SHORT_FORM, new Object[]{true, new Union(true)});
        values.put(Attribute._DURATION_TYPE_SHORT_FORM, new Object[]{2.5, new Duration(2.5)});
        values.put(Attribute._FLOAT_TYPE_SHORT_FORM, new Object[]{0.5, new Union(0.5f)});
        values.put(Attribute._DOUBLE_TYPE_SHORT_FORM, new Object[]{-3, new Union(-3.0)});
        values.put(Attribute._IDENTIFIER_TYPE_SHORT_FORM, new Object[]{"name", new Identifier("name")});
        values.put(Attribute._OCTET_TYPE_SHORT_FORM, new Object[]{-128, new Union((byte) -128)});
        values.put(Attribute._UOCTET_TYPE_SHORT_FORM, new Object[]{255, new UOctet((short) 255)});
        values.put(Attribute._SHORT_TYPE_SHORT_FORM, new Object[]{-5, new Union((short) -5)});
        values.put(Attribute._USHORT_TYPE_SHORT_FORM, new Object[]{65535, new UShort(65535)});
        values.put(Attribute._INTEGER_TYPE_SHORT_FORM, new Object[]{7, new Union(7)});
        values.put(Attribute._UINTEGER_TYPE_SHORT_FORM, new Object[]{4294967295L, new UInteger(4294967295L)});
        values.put(Attribute._LONG_TYPE_SHORT_FORM, new Object[]{-9L, new Union(-9L)});
        values.put(Attribute._ULONG_TYPE_SHORT_FORM, new Object[]{"18446744073709551615",
            new ULong(new BigInteger("18446744073709551615"))});
        values.put(Attribute._STRING_TYPE_SHORT_FORM, new Object[]{"text", new Union("text")});
        values.put(Attribute._TIME_TYPE_SHORT_FORM, new Object[]{"1970-01-01T00:00:01.5Z", new Time(1500)});
        values.put(Attribute._FINETIME_TYPE_SHORT_FORM, new Object[]{"1970-01-01T00:00:01.000000002Z",
            new FineTime(1_000_000_002L)});
        values.put(Attribute._URI_TYPE_SHORT_FORM, new Object[]{"maltcp://host", new URI("maltcp://host")});

        for (Map.Entry<Integer, Object[]> entry : values.entrySet()) {
            Attribute expected = (Attribute) entry.getValue()[1];
            Assert.assertEquals("The value has the type to test", entry.getKey().intValue(),
                    expected.getTypeId().getSFP());
            Assert.assertEquals(expected, convert(expected.getTypeId(), entry.getValue()[0]));
            Assert.assertEquals("The value of an argument of an action",
                    expected, convertAnyAttribute(entry.getKey(), entry.getValue()[0]));
        }
    }

    @Test
    public void aTimeCanAlsoBeGivenAsInTheAnswers() {
        Assert.assertEquals(new Time(1500), convert(new Time().getTypeId(), "1500"));
        Assert.assertEquals(new FineTime(1500), convert(new FineTime().getTypeId(), "1500"));
    }

    @Test
    public void aValueThatDoesNotFitItsTypeIsRefused() {
        assertRefused(new UOctet().getTypeId(), 256, "'x' is not valid");
        assertRefused(new Union(0).getTypeId(), 4294967296L, "'x' does not fit in the type Integer");
        assertRefused(new Union(0).getTypeId(), 1.5, "'x' does not fit in the type Integer");
        assertRefused(new Union(0f).getTypeId(), 1e300, "'x' does not fit in the type Float");
        assertRefused(new Union(0d).getTypeId(), Double.POSITIVE_INFINITY, "'x' does not fit in the type Double");
        assertRefused(new Union(0L).getTypeId(), "many", "'x' must be a number");
        assertRefused(new Union(true).getTypeId(), "yes", "'x' is not valid");
        assertRefused(new Time().getTypeId(), "tomorrow", "'x' must be a time");
        assertRefused(new Blob().getTypeId(), "?", "'x' is not valid");
        assertRefused(new Union("").getTypeId(), List.of("a"), "'x' must be a single value");
        assertRefused(new IdentifierList().getTypeId(), "a", "'x' must be an array");
    }

    @Test
    public void anEnumerationIsGivenByName() {
        OperationField[] fields = fieldsOf(PackageManagementServiceInfo.FINDPACKAGE_OP);
        JsonObject types = MoJsonConverter.schemaOf(fields).getAsJsonObject("properties").getAsJsonObject("types");
        JsonArray names = types.getAsJsonObject("items").getAsJsonArray("enum");
        Assert.assertEquals("[\"APP\",\"DEPENDENCY\",\"JAVA\",\"MISSION\",\"NMF\",\"DELTA\"]", names.toString());

        Object[] body = MoJsonConverter.toBody(fields, Map.of("names", List.of("*"), "types", List.of("DELTA", "APP")));
        PackageTypeList expected = new PackageTypeList();
        expected.add(PackageType.DELTA);
        expected.add(PackageType.APP);
        Assert.assertEquals(expected, body[1]);

        assertRefused(fields, Map.of("names", List.of("*"), "types", List.of("ZIP")),
                "'types[0]' must be one of: APP, DEPENDENCY");
    }

    @Test
    public void aCompositeIsGivenAsAnObject() {
        OperationField[] fields = fieldsOf(PackageManagementServiceInfo.INSTALL_OP);
        JsonObject approval = MoJsonConverter.schemaOf(fields).getAsJsonObject("properties")
                .getAsJsonObject("packages").getAsJsonObject("items");
        Assert.assertEquals("[\"name\"]", approval.getAsJsonArray("required").toString());
        Assert.assertTrue("Each field says what it is for", approval.getAsJsonObject("properties")
                .getAsJsonObject("checksum").get("description").getAsString().contains("SHA-256"));

        Object[] body = MoJsonConverter.toBody(fields, Map.of("packages", List.of(
                Map.of("name", "a.nmfpack"),
                Map.of("name", "b.nmfpack", "checksum", "00ff", "permissions", List.of("Supervisor.Platform.GPS")))));
        StringList permissions = new StringList();
        permissions.add("Supervisor.Platform.GPS");
        PackageApprovalList expected = new PackageApprovalList();
        expected.add(new PackageApproval(new Identifier("a.nmfpack"), null, null));
        expected.add(new PackageApproval(new Identifier("b.nmfpack"), "00ff", permissions));
        Assert.assertEquals(expected, body[0]);
    }

    @Test
    public void aFieldThatIsMissingOrNotKnownIsRefused() {
        OperationField[] fields = fieldsOf(PackageManagementServiceInfo.INSTALL_OP);
        assertRefused(fields, Map.of(), "'packages' is missing");
        assertRefused(fields, null, "'packages' is missing");
        assertRefused(fields, Map.of("packages", List.of(Map.of("checksum", "00ff"))), "'packages[0].name' is missing");
        // Otherwise the package would be installed without a check of its checksum
        assertRefused(fields, Map.of("packages", List.of(Map.of("name", "a.nmfpack", "sha256", "00ff"))),
                "'packages[0].sha256' is not known. The fields are: name, checksum, permissions");
        assertRefused(fields, Map.of("packages", List.of("a.nmfpack")), "'packages[0]' must be an object");
    }

    @Test
    public void aValueOfAnyTypeIsGivenWithItsType() {
        OperationField[] fields = fieldsOf(ActionServiceInfo.EXECUTEACTION_OP);
        Object[] body = MoJsonConverter.toBody(fields, Map.of("executionRequest", Map.of(
                "definitionId", 5,
                "argumentValues", List.of(
                        Map.of("value", Map.of("type", "STRING", "value", "nmf-6.1-to-6.2.nmfpack")),
                        Map.of("value", Map.of("type", "UINTEGER", "value", 3)),
                        Map.of("value", Map.of("type", "FLOAT", "value", 0.5))))));
        AttributeValueList values = new AttributeValueList();
        values.add(new AttributeValue(new Union("nmf-6.1-to-6.2.nmfpack")));
        values.add(new AttributeValue(new UInteger(3)));
        values.add(new AttributeValue(new Union(0.5f)));
        Assert.assertEquals(new ExecutionRequest(5L, values, null), body[0]);

        assertRefused(fields, Map.of("executionRequest", Map.of("definitionId", 5, "argumentValues",
                List.of(Map.of("value", "text")))), "'executionRequest.argumentValues[0].value' must be an object");
        assertRefused(fields, Map.of("executionRequest", Map.of("definitionId", 5, "argumentValues",
                List.of(Map.of("value", Map.of("type", "TEXT", "value", "text"))))),
                "'executionRequest.argumentValues[0].value.type' must be one of: BLOB, BOOLEAN");
    }

    @Test
    public void theArgumentsOfEachOperationKeepTheirTypeAndArriveAsGiven() throws Exception {
        Set<String> notSupported = new TreeSet<>();
        int supported = 0;
        List<MALArea> areas = List.of(COMHelper.COM_AREA, MCHelper.MC_AREA, SMHelper.SM_AREA,
                PlatformHelper.PLATFORM_AREA);
        for (MALArea area : areas) {
            for (ServiceInfo service : area.getServices()) {
                for (MALOperation op : service.getOperations()) {
                    if (op instanceof MALPubSubOperation) {
                        continue;
                    }
                    String name = service.getName().getValue() + "_" + op.getName().getValue();
                    OperationField[] fields = fieldsOf(op);
                    JsonObject schema;
                    try {
                        schema = MoJsonConverter.schemaOf(fields);
                    } catch (MoJsonConverter.UnsupportedTypeException ex) {
                        notSupported.add(name);
                        continue;
                    }
                    supported++;
                    checkArguments(name, fields, sampleOf(schema, true));
                    checkArguments(name, fields, sampleOf(schema, false));
                }
            }
        }
        Assert.assertEquals(NOT_SUPPORTED, notSupported);
        Assert.assertTrue("The operations of the services are checked: " + supported, supported > 80);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    private static OperationField[] fieldsOf(MALOperation op) {
        return op.getFieldsOnStage(OperationToolMapper.inputStageFor(op));
    }

    private static Object convert(TypeId type, Object json) {
        OperationField field = new OperationField("x", false, type.getTypeId());
        return MoJsonConverter.toBody(new OperationField[]{field}, Map.of("x", json))[0];
    }

    private static Attribute convertAnyAttribute(int type, Object json) {
        Object[] body = MoJsonConverter.toBody(fieldsOf(ActionServiceInfo.EXECUTEACTION_OP),
                Map.of("executionRequest", Map.of("definitionId", 1, "argumentValues", List.of(Map.of("value",
                        Map.of("type", AttributeType.BLOB.fromValue(type).toString(), "value", json))))));
        return ((ExecutionRequest) body[0]).getArgumentValues().get(0).getValue();
    }

    private static void assertRefused(TypeId type, Object json, String reason) {
        OperationField field = new OperationField("x", false, type.getTypeId());
        assertRefused(new OperationField[]{field}, Map.of("x", json), reason);
    }

    private static void assertRefused(OperationField[] fields, Map<String, Object> arguments, String reason) {
        try {
            MoJsonConverter.toBody(fields, arguments);
        } catch (IllegalArgumentException ex) {
            Assert.assertTrue(ex.getMessage(), ex.getMessage().startsWith(reason));
            return;
        }
        Assert.fail("It must be refused: " + arguments);
    }

    /**
     * Checks that each argument has the type of its field, is only NULL if it
     * was not given, and is the same after it was sent to a provider.
     */
    private static void checkArguments(String name, OperationField[] fields, Object sample) throws Exception {
        Map<String, Object> arguments = new HashMap<>();
        ((Map<?, ?>) sample).forEach((key, value) -> arguments.put((String) key, value));

        Object[] body = MoJsonConverter.toBody(fields, arguments);
        for (int i = 0; i < fields.length; i++) {
            String field = name + "." + fields[i].getFieldName();
            Assert.assertEquals(field + " is NULL only if it was not given",
                    arguments.containsKey(fields[i].getFieldName()), body[i] != null);
            if (body[i] == null) {
                continue;
            }
            Element element = (Element) body[i];
            Assert.assertEquals(field + " has the type of its field",
                    fields[i].getTypeId().longValue(), element.getTypeId().getTypeId());
            Assert.assertEquals(field + " arrives as it was sent", element, sendAndReceive(element, fields[i]));
        }
    }

    private static Element sendAndReceive(Element element, OperationField field) throws Exception {
        MALElementStreamFactory factory = MALElementStreamFactory.newFactoryForClass(
                "esa.mo.mal.encoder.binary.variable.VariableBinaryStreamFactory", new HashMap<>());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        MALElementOutputStream out = factory.createOutputStream(bytes);
        out.writeElement(element, field);
        out.close();
        return factory.createInputStream(new ByteArrayInputStream(bytes.toByteArray()))
                .readElement(element.createElement(), field);
    }

    /**
     * Returns arguments that fit a JSON Schema, as the JSON parser of the MCP
     * SDK gives them.
     *
     * @param schema the schema
     * @param withOptional whether to give the properties that are not required
     */
    private static Object sampleOf(JsonObject schema, boolean withOptional) {
        if (schema.get("type").isJsonArray()) {
            return 1; // The value of a sample of any type, which is an UOctet below
        }
        switch (schema.get("type").getAsString()) {
            case "object":
                List<String> required = new ArrayList<>();
                for (JsonElement property : schema.getAsJsonArray("required")) {
                    required.add(property.getAsString());
                }
                Map<String, Object> object = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> property : schema.getAsJsonObject("properties").entrySet()) {
                    if (withOptional || required.contains(property.getKey())) {
                        object.put(property.getKey(), sampleOf(property.getValue().getAsJsonObject(), withOptional));
                    }
                }
                return object;
            case "array":
                Object entry = sampleOf(schema.getAsJsonObject("items"), withOptional);
                return List.of(entry, entry);
            case "integer":
                return 1;
            case "number":
                return 1.5;
            case "boolean":
                return true;
            default:
                if (schema.has("enum")) {
                    JsonArray names = schema.getAsJsonArray("enum");
                    boolean isAttributeType = names.contains(GSON.toJsonTree("UOCTET"));
                    return (isAttributeType) ? "UOCTET" : names.get(names.size() - 1).getAsString();
                }
                if (schema.has("contentEncoding")) {
                    return "AQID";
                }
                return (schema.has("format")) ? "2026-12-31T12:00:00Z" : "text";
        }
    }
}
