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

import esa.mo.nmf.mcp.MoDataTypes.Field;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.ccsds.moims.mo.mal.structures.Composite;

/**
 * Builds the result of a tool call from the fields that a provider sent. Each
 * field is a line of text, which has only the length of a Blob. The content of
 * a Blob is added if an MCP client can read it: a PNG or JPEG picture as a
 * picture, and a text, such as the service XML of an area, as text.
 */
final class AnswerBuilder {

    private final StringBuilder text = new StringBuilder();
    private final List<McpTool.Picture> pictures = new ArrayList<>();

    /** Adds a text. */
    void addText(String more) {
        text.append(more);
    }

    /** Adds a field, and the content of the Blobs in its value. */
    void addField(String name, Object value) {
        text.append(name).append(": ").append(value).append("\n");
        addContents(name, value);
    }

    /** Adds the text and the pictures of another result. */
    void add(McpTool.Result result) {
        text.append(result.text());
        pictures.addAll(result.pictures());
    }

    /** Returns everything that was added, as the result of a call that succeeded or failed. */
    McpTool.Result toResult(boolean isError) {
        return new McpTool.Result(text.toString(), List.copyOf(pictures), isError);
    }

    /** Adds the content of the Blobs in a value, each with the path to it, such as picture.content. */
    private void addContents(String path, Object value) {
        if (value instanceof Blob) {
            addContent(path, ((Blob) value).getValue());
        } else if (value instanceof List) {
            List<?> entries = (List<?>) value;
            for (int i = 0; i < entries.size(); i++) {
                addContents(path + "[" + i + "]", entries.get(i));
            }
        } else if (value instanceof Composite) {
            for (Field field : MoDataTypes.INSTANCE.find(((Composite) value).getTypeId()).fields()) {
                addContents(path + "." + field.name(), valueOf(field, value));
            }
        }
    }

    private void addContent(String path, byte[] content) {
        String pictureType = pictureTypeOf(content);
        if (pictureType != null) {
            pictures.add(new McpTool.Picture(pictureType, content));
            text.append(path).append(" is attached as a picture (").append(pictureType).append(")\n");
            return;
        }
        String contentText = textOf(content);
        if (contentText != null) {
            text.append(path).append(" is this text:\n").append(contentText).append("\n");
        }
    }

    /** Returns the value of a field of a composite, from the getter that the generated class has for it. */
    static Object valueOf(Field field, Object composite) {
        String getter = "get" + Character.toUpperCase(field.name().charAt(0)) + field.name().substring(1);
        try {
            return composite.getClass().getMethod(getter).invoke(composite);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(composite.getClass() + " does not have the fields of its XML", ex);
        }
    }

    /** Returns the MIME type of a picture that an MCP client can show, or null for any other content. */
    private static String pictureTypeOf(byte[] content) {
        if (startsWith(content, 0x89, 'P', 'N', 'G')) {
            return "image/png";
        }
        return (startsWith(content, 0xFF, 0xD8, 0xFF)) ? "image/jpeg" : null;
    }

    private static boolean startsWith(byte[] content, int... signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((content[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    /** Returns the content as text, or null if it is empty or not a text in UTF-8. */
    private static String textOf(byte[] content) {
        String decoded;
        try {
            decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException ex) {
            return null;
        }
        boolean isText = decoded.chars()
                .noneMatch(character -> Character.isISOControl(character) && "\t\r\n".indexOf(character) < 0);
        return (isText && !decoded.isEmpty()) ? decoded : null;
    }
}
