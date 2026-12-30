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

import io.modelcontextprotocol.spec.McpSchema;
import java.util.Base64;
import java.util.List;
import org.junit.Assert;
import org.junit.Test;

/**
 * The {@link McpAdapterServer} gives the text and the pictures of a result to
 * the MCP client.
 */
public class McpAdapterServerTest {

    @Test
    public void aResultIsATextFollowedByItsPictures() {
        byte[] content = {1, 2, 3};
        McpSchema.CallToolResult result = McpAdapterServer.toCallToolResult(new McpTool.Result(
                "text", List.of(new McpTool.Picture("image/png", content)), false));

        Assert.assertEquals(2, result.content().size());
        Assert.assertEquals("text", ((McpSchema.TextContent) result.content().get(0)).text());
        McpSchema.ImageContent picture = (McpSchema.ImageContent) result.content().get(1);
        Assert.assertEquals("image/png", picture.mimeType());
        Assert.assertArrayEquals(content, Base64.getDecoder().decode(picture.data()));
        Assert.assertFalse(result.isError());
    }

    @Test
    public void aFailedCallIsReportedAsAnError() {
        McpSchema.CallToolResult result = McpAdapterServer.toCallToolResult(new McpTool.Result("reason", true));

        Assert.assertEquals(1, result.content().size());
        Assert.assertTrue(result.isError());
    }
}
