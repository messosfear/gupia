package dev.gupia.ide.plugin.builtin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import dev.gupia.ide.plugin.CompletionItem;
import dev.gupia.ide.plugin.CompletionRequest;
import dev.gupia.ide.plugin.TokenType;
import dev.gupia.ide.util.FileUtils;

public class KotlinLanguageSupportTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void highlightsKeywordsStringsAndComments() {
        KotlinLanguageSupport support = new KotlinLanguageSupport();
        List<TokenType> types = new ArrayList<>();
        support.highlight("fun main() { println(\"hi\") } // note",
                (start, end, type, style) -> types.add(type));
        assertTrue(types.contains(TokenType.KEYWORD));
        assertTrue(types.contains(TokenType.STRING));
        assertTrue(types.contains(TokenType.COMMENT));
    }

    @Test
    public void completesDeclarationsInCurrentFile() {
        KotlinLanguageSupport support = new KotlinLanguageSupport();
        String text = "class MyThing {}\nfun main() {}\nMy";
        List<CompletionItem> items = support.complete(new CompletionRequest(
                text, text.length(), null, null));
        boolean found = false;
        for (CompletionItem item : items) {
            if (item.label.equals("MyThing")) {
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    public void completesDeclarationsFromProjectFiles() throws Exception {
        File root = temporaryFolder.newFolder("project");
        FileUtils.writeText(new File(root, "Helper.kt"), "fun helperFunction() {}\n");
        KotlinLanguageSupport support = new KotlinLanguageSupport();
        List<CompletionItem> items = support.complete(new CompletionRequest(
                "hel", 3, null, root));
        assertEquals("helperFunction", items.get(0).label);
    }
}
