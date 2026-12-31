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
package esa.mo.com.impl.sync;

import esa.mo.com.impl.archive.encoding.BinaryEncoder;
import esa.mo.com.impl.util.COMObjectStructure;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncStub;
import org.ccsds.moims.mo.com.structures.ObjectType;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.MALHelper;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Element;
import org.ccsds.moims.mo.mal.structures.Identifier;
import org.ccsds.moims.mo.mal.structures.IdentifierList;
import org.ccsds.moims.mo.mal.structures.IntegerList;
import org.ccsds.moims.mo.mal.structures.StringList;
import org.ccsds.moims.mo.mal.structures.Time;
import org.ccsds.moims.mo.mal.structures.UOctet;
import org.ccsds.moims.mo.mal.structures.UShort;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Tests that the objects which ArchiveSync sends are either all decoded, or
 * none is: the provider deletes them once the consumer has them, so an object
 * that is left out without a word is lost.
 */
public class DecodeObjectsTest {

    private static final ObjectType TYPE = new ObjectType(
            new UShort(200), new UShort(1), new UOctet((short) 1), new UShort(1));
    private static final IdentifierList DOMAIN = new IdentifierList();
    private static final String PROVIDER = "maltcp://127.0.0.1:1024/provider";
    private static final int PROVIDER_ID = 1;

    @BeforeClass
    public static void loadTheTypesOfTheBodies() {
        MALContextFactory.getElementsRegistry().loadFullArea(MALHelper.MAL_AREA);
    }

    @Test
    public void allTheObjectsAreDecoded() throws Exception {
        List<COMObjectStructure> objects = decode(
                object(1, encoded(new Identifier("one"))),
                object(2, null),
                object(3, encoded(new Identifier("three"))));

        Assert.assertEquals(3, objects.size());
        Assert.assertEquals(new Identifier("one"), objects.get(0).getObject());
        Assert.assertNull(objects.get(1).getObject());
        Assert.assertEquals(new Identifier("three"), objects.get(2).getObject());

        for (int i = 0; i < 3; i++) {
            Assert.assertEquals(Long.valueOf(i + 1), objects.get(i).getObjId());
            Assert.assertEquals(TYPE, objects.get(i).getObjType());
            Assert.assertEquals(PROVIDER, objects.get(i).getProviderURI().getValue());
        }
    }

    @Test
    public void nothingIsDecodedWhenTheDataEndsInTheMiddleOfAnObject() throws Exception {
        byte[] last = object(2, encoded(new Identifier("two")));

        Assert.assertNull(decode(object(1, null), Arrays.copyOf(last, last.length - 1)));
    }

    @Test
    public void nothingIsDecodedWhenAnObjectCannotBeRead() throws Exception {
        byte[] damaged = object(2, null);
        damaged[2] = (byte) 0xFF; // In the object type: its area number becomes too large for a UShort
        damaged[3] = (byte) 0xFF;

        Assert.assertNull(decode(object(1, null), damaged, object(3, null)));
    }

    @Test
    public void nothingIsDecodedWithoutTheProviderOfAnObject() throws Exception {
        ArchiveSyncStub withoutWords = new ArchiveSyncStub(null) {
            @Override
            public StringList getDictionary(IntegerList ids) {
                return new StringList();
            }
        };

        Assert.assertNull(EncodeDecode.decodeFromCompressedByteArrayList(
                compressed(object(1, null)), new Dictionary(), withoutWords, DOMAIN, new HashSet<>()));
    }

    /**
     * The object is left out and its type is reported, the others are decoded.
     */
    @Test
    public void anObjectIsLeftOutWhenItsBodyCannotBeDecoded() throws Exception {
        byte[] unknownType = encoded(new Identifier("two"));
        unknownType[1] ^= 0x7F;
        Set<ObjectType> undecodedTypes = new HashSet<>();

        List<COMObjectStructure> objects = decode(undecodedTypes, object(1, encoded(new Identifier("one"))),
                object(2, unknownType), object(3, null));

        Assert.assertEquals(2, objects.size());
        Assert.assertEquals(Long.valueOf(1), objects.get(0).getObjId());
        Assert.assertEquals(Long.valueOf(3), objects.get(1).getObjId());
        Assert.assertEquals(Collections.singleton(TYPE), undecodedTypes);
    }

    private static List<COMObjectStructure> decode(byte[]... objects) throws IOException {
        Set<ObjectType> undecodedTypes = new HashSet<>();
        List<COMObjectStructure> decoded = decode(undecodedTypes, objects);
        Assert.assertTrue("types that could not be decoded: " + undecodedTypes, undecodedTypes.isEmpty());
        return decoded;
    }

    private static List<COMObjectStructure> decode(Set<ObjectType> undecodedTypes, byte[]... objects)
            throws IOException {
        Dictionary dictionary = new Dictionary();
        dictionary.defineWord(PROVIDER_ID, PROVIDER);
        return EncodeDecode.decodeFromCompressedByteArrayList(
                compressed(objects), dictionary, null, DOMAIN, undecodedTypes);
    }

    private static List<byte[]> compressed(byte[]... objects) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        for (byte[] object : objects) {
            bytes.write(object);
        }

        return Collections.singletonList(EncodeDecode.compress(bytes.toByteArray()));
    }

    /**
     * Encodes an object as the provider does.
     */
    private static byte[] object(long id, byte[] body) throws MALException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BinaryEncoder encoder = new BinaryEncoder(bytes);
        encoder.encodeShort((short) PROVIDER_ID);
        encoder.encodeElement(TYPE);
        encoder.encodeNullableLong(null);
        encoder.encodeNullableBlob((body == null) ? null : new Blob(body));
        encoder.encodeLong(id);
        encoder.encodeTime(new Time(1000));
        return bytes.toByteArray();
    }

    private static byte[] encoded(Element body) throws MALException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BinaryEncoder encoder = new BinaryEncoder(bytes);
        encoder.encodeLong(body.getTypeId().getTypeId());
        encoder.encodeNullableElement(body);
        return bytes.toByteArray();
    }
}
