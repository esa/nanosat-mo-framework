/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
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
package esa.mo.nmf.mcp;

import java.nio.charset.StandardCharsets;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.File;
import org.ccsds.moims.mo.mal.structures.FileList;
import org.ccsds.moims.mo.mal.structures.Union;
import org.junit.Assert;
import org.junit.Test;

/**
 * The {@link AnswerBuilder} returns each field of an answer as a line of text,
 * and the content of a Blob if an MCP client can read it.
 */
public class AnswerBuilderTest {

    private final AnswerBuilder answer = new AnswerBuilder();

    @Test
    public void eachFieldIsALineOfText() {
        answer.addField("id", new Union(5L));
        answer.addField("name", null);
        McpTool.Result result = answer.toResult(false);

        Assert.assertEquals("id: 5\nname: null\n", result.text());
        Assert.assertTrue(result.pictures().isEmpty());
        Assert.assertFalse(result.isError());
    }

    @Test
    public void aPictureIsReturnedAsAPicture() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0};
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0};
        answer.addField("first", new Blob(png));
        answer.addField("second", new Blob(jpeg));
        McpTool.Result result = answer.toResult(false);

        Assert.assertEquals(2, result.pictures().size());
        Assert.assertEquals("image/png", result.pictures().get(0).mimeType());
        Assert.assertArrayEquals(png, result.pictures().get(0).content());
        Assert.assertEquals("image/jpeg", result.pictures().get(1).mimeType());
        Assert.assertTrue("The text says which field is the picture: " + result.text(),
                result.text().contains("\nsecond is attached as a picture (image/jpeg)\n"));
    }

    @Test
    public void aTextInAFileIsReturnedAsText() {
        String xml = "<area name=\"COM\">\n\t<!-- \u00e9 -->\n</area>";
        FileList files = new FileList();
        files.add(new File("area.xml", null, null, null, null, new Blob(xml.getBytes(StandardCharsets.UTF_8)), null));
        answer.addField("xmlFiles", files);

        String text = answer.toResult(false).text();
        Assert.assertTrue(text, text.endsWith("\nxmlFiles[0].content is this text:\n" + xml + "\n"));
    }

    @Test
    public void anyOtherContentIsOnlyGivenByItsLength() {
        byte[][] contents = {{}, {1, 2, 3}, {'P', 'K', 3, 4}, {(byte) 0xC3, 'a'}, {(byte) 0x89, 'P'}};
        for (byte[] content : contents) {
            Blob blob = new Blob(content);
            AnswerBuilder other = new AnswerBuilder();
            other.addField("chunk", blob);

            Assert.assertEquals("chunk: " + blob + "\n", other.toResult(false).text());
            Assert.assertTrue(other.toResult(false).pictures().isEmpty());
        }
    }
}
