/* ----------------------------------------------------------------------------
 * Copyright (C) 2021      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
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

import esa.mo.com.impl.archive.encoding.BinaryDecoder;
import esa.mo.com.impl.archive.encoding.BinaryEncoder;
import esa.mo.com.impl.archive.db.COMObjectEntity;
import esa.mo.com.impl.provider.ArchiveManager;
import esa.mo.com.impl.util.COMObjectStructure;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.ccsds.moims.mo.com.archivesync.consumer.ArchiveSyncStub;
import org.ccsds.moims.mo.com.structures.*;
import org.ccsds.moims.mo.mal.MALContextFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.helpertools.helpers.HelperDomain;
import org.ccsds.moims.mo.mal.structures.*;

/**
 * Encodes and decodes COM objects to and from bytes.
 *
 * @author Cesar Coelho
 */
public class EncodeDecode {
    private EncodeDecode() {
    }


    private static final Logger LOGGER = Logger.getLogger(EncodeDecode.class.getName());

    /**
     * Encodes a database COM object to byte array.
     *
     * @param entity The object to encode
     * @param manager The archive manager for fast object details retrieval
     * @param dictionary Dictionary mapping strings to integers
     * @return The byte array holding the encoded COM object
     */
    public static byte[] encodeToByteArray(final COMObjectEntity entity, ArchiveManager manager,
            Dictionary dictionary) {
        try {
            final ByteArrayOutputStream outputBytesStream = new ByteArrayOutputStream();
            final BinaryEncoder encoder = new BinaryEncoder(outputBytesStream);

            encodeEntity(entity, manager, dictionary, encoder);

            byte[] output = outputBytesStream.toByteArray();
            encoder.close();

            return output;
        } catch (Exception ex) {
            LOGGER.log(Level.SEVERE, "The object could not be encoded: " + entity, ex);
        }

        return new byte[0]; // Return an empty byte array
    }

    /**
     * Encodes and compresses the given COM object entities into a byte array.
     * An entity that cannot be encoded is left out.
     *
     * @param entities the entities
     * @param manager the manager
     * @param dictionary the dictionary
     * @param encoded receives the entities that are in the byte array
     * @return the encode to compressed byte array
     */
    public static byte[] encodeToCompressedByteArray(final List<COMObjectEntity> entities,
            ArchiveManager manager, Dictionary dictionary, List<COMObjectEntity> encoded) {
        ByteArrayOutputStream bytesOutputStream = new ByteArrayOutputStream();

        for (COMObjectEntity entity : entities) {
            byte[] bytes = encodeToByteArray(entity, manager, dictionary);

            if (bytes.length != 0) {
                bytesOutputStream.writeBytes(bytes);
                encoded.add(entity);
            }
        }

        if (encoded.isEmpty()) {
            return new byte[0];
        }
        try {
            byte[] uncompressedOutput = bytesOutputStream.toByteArray();
            LOGGER.log(Level.FINE, "Uncompressed objects size: " + uncompressedOutput.length + " bytes");

            byte[] output = compress(uncompressedOutput);
            LOGGER.log(Level.FINE, "Compressed objects size: " + (output.length - 4) + " bytes");

            return output;
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "The objects could not be compressed", ex);
            encoded.clear();
        }

        return new byte[0]; // Return an empty byte array
    }

    /**
     * Decodes and decompresses the given chunks into a list of COM object structures.
     *
     * @param chunks the chunks, in their order
     * @param dictionary the dictionary
     * @param archiveSyncService the archive sync service
     * @param domain the domain
     * @param undecodedTypes receives the types of the objects that are not in the
     * list, because their body could not be decoded
     * @return the objects, or null if the data is damaged
     */
    public static ArrayList<COMObjectStructure> decodeFromCompressedByteArrayList(List<byte[]> chunks,
            Dictionary dictionary, ArchiveSyncStub archiveSyncService, IdentifierList domain,
            Set<ObjectType> undecodedTypes) {
        if (chunks.isEmpty()) {
            return new ArrayList<>();
        }

        byte[] bytes = decompress(chunks);
        if (bytes == null) {
            return null;
        }

        return decodeFromByteArray(dictionary, archiveSyncService, domain, bytes, undecodedTypes);
    }

    /**
     * Compresses the given bytes, preceded by their uncompressed size in 4 bytes.
     *
     * @param uncompressed the bytes to compress
     * @return the uncompressed size followed by the compressed bytes
     * @throws IOException if the bytes cannot be compressed
     */
    static byte[] compress(byte[] uncompressed) throws IOException {
        ByteArrayOutputStream compressedBytesOutputStream = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressedBytesOutputStream)) {
            gzip.write(uncompressed);
        }
        byte[] compressedBytes = compressedBytesOutputStream.toByteArray();

        byte[] uncompressedSize = ByteBuffer.allocate(4).putInt(uncompressed.length).array();
        byte[] output = new byte[4 + compressedBytes.length];

        System.arraycopy(uncompressedSize, 0, output, 0, 4);
        System.arraycopy(compressedBytes, 0, output, 4, compressedBytes.length);
        return output;
    }

    /**
     * Decompresses the bytes that {@link #compress(byte[])} produced, received
     * in chunks.
     *
     * @param chunks the chunks, in their order
     * @return the decompressed bytes, or null if they cannot be decompressed
     */
    static byte[] decompress(List<byte[]> chunks) {
        List<InputStream> streams = new ArrayList<>(chunks.size());

        for (byte[] chunk : chunks) {
            streams.add(new ByteArrayInputStream(chunk));
        }

        DataInputStream data = new DataInputStream(new SequenceInputStream(Collections.enumeration(streams)));

        try {
            int uncompressedSize = data.readInt(); // first 4 bytes are the size of uncompressed data

            try (GZIPInputStream gzip = new GZIPInputStream(data)) {
                // The memory is reserved as the data is inflated: the declared size can be wrong
                byte[] bytes = gzip.readNBytes(Math.max(0, uncompressedSize));

                // The checksum is verified when the end of the stream is read
                if (bytes.length != uncompressedSize || gzip.read() != -1) {
                    throw new IOException("The size of the data is not the declared one: " + uncompressedSize);
                }

                return bytes;
            }
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "The objects could not be decompressed", ex);
            return null;
        }
    }

    private static void encodeEntity(COMObjectEntity entity, ArchiveManager manager,
            Dictionary dictionary, BinaryEncoder encoder) throws Exception {
        URI providerURI = manager.getFastProviderURI().getProviderURI(entity.getProviderURI());
        // An object can be stored without a provider
        Integer providerURIId = dictionary.getWordId((providerURI == null) ? "" : providerURI.getValue());
        if (providerURIId.shortValue() != providerURIId) {
            throw new MALException("The dictionary is full: the id " + providerURIId + " is not a Short");
        }
        encoder.encodeShort(providerURIId.shortValue());

        ObjectType objType = manager.getFastObjectType().getObjectType(entity.getObjectTypeId());
        encoder.encodeElement(objType);

        Long relatedLink = entity.getRelatedLink();
        encoder.encodeNullableLong(relatedLink);

        byte[] array = entity.getObjectEncoded();
        Blob value = (array == null) ? null : new Blob(array);
        encoder.encodeNullableBlob(value);

        encoder.encodeLong(entity.getObjectId());
        encoder.encodeTime(entity.getTimestamp().toTime());
    }

    private static ArrayList<COMObjectStructure> decodeFromByteArray(Dictionary dictionary,
            ArchiveSyncStub archiveSyncService, IdentifierList domain, byte[] bytes,
            Set<ObjectType> undecodedTypes) {
        ArrayList<COMObjectStructure> objs = new ArrayList<>();
        final BinaryDecoder decoder = new BinaryDecoder(bytes);

        while (!decoder.isAtEnd()) {
            try {
                Short providerURIId = decoder.decodeShort();
                ObjectType objType = (ObjectType) decoder.decodeElement(new ObjectType());

                Long relatedLink = decoder.decodeNullableLong();
                Blob blob = decoder.decodeNullableBlob();
                Element element = null;
                boolean bodyIsDecoded = true;

                if (blob != null) {
                    try {
                        final BinaryDecoder binDec = new BinaryDecoder(blob.getValue());
                        final Long sfp = binDec.decodeLong();
                        Element newEle = MALContextFactory.getElementsRegistry().createElement(sfp);
                        element = binDec.decodeNullableElement((Element) newEle);
                    } catch (Exception ex) {
                        bodyIsDecoded = false;

                        if (undecodedTypes.add(objType)) { // Logged once per type: there can be thousands of objects
                            LOGGER.log(Level.SEVERE, "The object body could not be decoded! "
                                    + "Usually happens when there's an update in the APIs. " + objType, ex);
                        }
                    }
                }

                Long objId = decoder.decodeLong();
                Time timestamp = decoder.decodeTime();

                if (!bodyIsDecoded) {
                    continue;
                }

                IntegerList ids = new IntegerList();

                if (!dictionary.exists((int) providerURIId)) {
                    ids.add((int) providerURIId);
                }

                if (!ids.isEmpty()) {
                    // Then request the dictionary from the provider side!
                    StringList strings = archiveSyncService.getDictionary(ids);

                    for (int j = 0; j < ids.size(); j++) {
                        dictionary.defineWord(ids.get(j), strings.get(j));
                        LOGGER.log(Level.FINE, "Defining id: " + ids.get(j) + " as word: " + strings.get(j));
                    }
                }

                URI providerURI = new URI(dictionary.getWord((int) providerURIId));

                ArchiveDetails archDetails = new ArchiveDetails(objId, relatedLink, timestamp, providerURI);

                objs.add(new COMObjectStructure(domain, objType, archDetails, element));
            } catch (Exception ex) {
                LOGGER.log(Level.SEVERE, "The objects could not be decoded", ex);
                return null; // It is not known where the next object starts
            }
        }

        return objs; // Return the list of objects
    }

}
