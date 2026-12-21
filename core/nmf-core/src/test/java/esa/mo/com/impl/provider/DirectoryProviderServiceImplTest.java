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
package esa.mo.com.impl.provider;

import org.ccsds.moims.mo.mal.structures.File;
import org.ccsds.moims.mo.mal.structures.FileList;
import org.junit.Assume;
import org.junit.Test;

import java.io.InputStream;
import java.net.URL;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/**
 * Tests for AreaXMLLoader.
 */
public class DirectoryProviderServiceImplTest {

    @Test
    public void loadAreaXML_wildcard_returnsAllXmlFiles() throws Exception {
        FileList result = AreaXMLExtractor.loadAreaXML("*");

        assertNotNull("Wildcard should return a non-null FileList", result);
        assertFalse("Wildcard should return at least one XML file", result.isEmpty());

        for (File file : result) {
            assertNotNull("File entry must not be null", file);
            assertTrue("File name must end with .xml", file.getName().endsWith(".xml"));
            assertEquals("MIME type must be application/xml", "application/xml", file.getMimeType());
            assertTrue("File content must not be empty", file.getContent().getValue().length > 0);
        }

        // The COM API jar is always on the classpath, so area051-COM.xml must be present
        Set<String> names = result.stream().map(File::getName).collect(Collectors.toSet());
        assertTrue("area051-COM.xml must be discoverable from the classpath", names.contains("area051-COM.xml"));
    }

    /**
     * A Supervisor serves getAreaXML many times in one process. Finding the
     * files opens each API jar through a JarURLConnection, whose JarFile is
     * shared by every URL of that jar while URL caching is on: the files must
     * still be readable after the first call, by the next calls and through
     * the other URLs of the same jar.
     */
    @Test
    public void loadAreaXML_canBeCalledAgainAndLeavesTheJarsReadable() throws Exception {
        URL comXml = getClass().getClassLoader().getResource("xml/area051-COM.xml");
        assertNotNull(comXml);
        Assume.assumeTrue("The COM XML must come from a jar for this test, not " + comXml,
                "jar".equals(comXml.getProtocol()));

        FileList first = AreaXMLExtractor.loadAreaXML("*");
        FileList second = AreaXMLExtractor.loadAreaXML("*");
        FileList single = AreaXMLExtractor.loadAreaXML("area051-COM.xml");

        assertEquals("The second call must return the same files", first.size(), second.size());
        assertNotNull("A file must still be found by name after the wildcard calls", single);
        assertEquals(1, single.size());

        // The same jar, read through a URL as the extractor itself does
        try (InputStream is = comXml.openStream()) {
            assertTrue("The jar must still be readable through its URL", is.readAllBytes().length > 0);
        }
    }

    /**
     * Two getAreaXML requests may run at the same time. A request that is
     * reading a file from a jar must not lose it because the other request
     * finished with the same jar.
     */
    @Test
    public void loadAreaXML_doesNotCloseAJarThatIsBeingRead() throws Exception {
        URL comXml = getClass().getClassLoader().getResource("xml/area051-COM.xml");
        assertNotNull(comXml);
        Assume.assumeTrue("The COM XML must come from a jar for this test, not " + comXml,
                "jar".equals(comXml.getProtocol()));

        try (InputStream reading = comXml.openStream()) {
            assertTrue(reading.read() >= 0); // The read has started
            AreaXMLExtractor.loadAreaXML("*"); // Another request runs to its end
            assertTrue("The read that had started must finish", reading.readAllBytes().length > 0);
        }
    }
}
