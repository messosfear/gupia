package dev.gupia.ide.editor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;

public class TextBufferTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void editsAndSavesWithoutFullTextSnapshots() throws Exception {
        File file = temporaryFolder.newFile("Main.java");
        java.nio.file.Files.write(file.toPath(),
                "class Main {\n    int value;\n}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        TextBuffer buffer = TextBuffer.load(file);
        assertEquals(30, buffer.length());
        String addition = "String text;\n    ";
        buffer.insert(13, addition);
        buffer.delete(13, 13 + addition.length());
        buffer.writeTo(file);

        String saved = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("class Main {\n    int value;\n}\n", saved);
    }
}
